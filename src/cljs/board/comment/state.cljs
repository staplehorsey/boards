(ns board.comment.state
  "Comments on a board's objects. Original: board.comment.state and
  board.comment.api.
  A comment is an item of the board, an :item-type :comment with :data
  {:attached-to-id :content :draft-content :published :rpos :user-id}. A
  thread's first comment is attached to an object (or, with an :rpos, to a
  point of the board); its replies are attached to that comment. Resolving a
  thread puts a :resolved time on the first comment. Content is a list of
  blocks: [[:p \"text\"]].
  A comment placed on no object has a :pos. Reactions are
  {:reacted-at {emoji time} :user-reactions {user-id #{emoji}}}.
  A mention is an element [:ref {:user-id id} \"@Name\"] (or {:team-id id}) in
  the content; the server tells the people they name. Threads whose badges
  overlap show as clusters (board.comment.cluster), a thread can be focused
  from a link, a notification or the comments panel (focus-comment), resolved
  threads are hidden unless shown, and the user's own settings for a board's
  comments (show resolved, the panel, notifications for all comments) are
  kept in the board's user item and the server."
  (:require [account.state.user]
            [app.api :as api]
            [app.snackbar.state :as snackbar]
            [app.transit :as transit]
            [common.shortcut :as shortcut]
            [clojure.string :as str]
            [common.comment.state.reactions]
            [common.comment.state.read-cursor]
            [common.comment.state.recipients]
            [common.reactions.state]
            [items.state :as items]
            [items.state.ops :as ops]
            [items.state.user-items :as user-items]
            [board.comment.cluster :as cluster]
            [board.comment.model :as model]
            [board.hover.state :as hover]
            [board.object.state.upd :as upd]
            [board.selection.state :as selection]
            [board.tool.state :as tool]
            [board.tool.views :as tool-views]
            [board.undo.state]
            [common.table.comment.state :as table-comment]
            [board.viewport.state :as viewport]
            [items.state.select]
            [uni.flow :as flow]))

(defn open-item-id
  "What the open comment box is about: its thread, else its object."
  [db]
  (let [{:keys [thread-id object-id]} (::open db)]
    (or thread-id (model/target-id object-id))))

(defn- load-recipients
  "Asks (next) for the recipients of the open comment."
  [db]
  (flow/dispatch-next db :common.comment.state.recipients/load-attached-to-recipients (open-item-id db)))

(def comment-item? model/comment-item?)
(def published-ms model/published-ms)
(def comments-in model/comments-in)
(def threads-in model/threads-in)
(def replies-in model/replies-in)
(def resolved? model/resolved?)
(def thread-for-object-in model/thread-for-object-in)
(def visible-threads model/visible-threads)
(def unread-count model/unread-count)
(def anchor model/anchor)
(def content->text model/content->text)

;; What is open: {:object-id the object commented on, :thread-id its thread
;; (nil while its first comment is being written), :reply? whether a reply
;; is being written, :editing the comment being edited}.
(flow/reg-sub ::open ::open)

(flow/reg-sub ::children
              (fn [children _vk] children)
              (fn [vk] [:items.state/parent-children (:file-id vk)]))

(flow/reg-sub ::replies
              ;; The replies of the thread started by comment `root-id`, oldest first.
              (fn [children _vk root-id] (vec (replies-in children root-id)))
              (fn [vk _root-id] [::children vk]))

(flow/reg-sub ::badges-hidden?
              ;; Whether the user hides the comment badges of board `file-id`: its item's
              ;; :hide-comments. Original: exd (with Epe), the :hide-badges? of Kxd.
              (fn [item _file-id] (boolean (get-in item [:data :hide-comments])))
              (fn [file-id] [::items/item file-id]))

(defn- file-comments-setting [ui k] (get-in ui [:data :comments k]))

;; Whether the user shows the resolved comments of board `file-id` (the
;; comments panel's switch), kept in the board's user item. Original: Sje.
(flow/reg-sub ::show-resolved?
              (fn [ui _file-id] (boolean (file-comments-setting ui :show-resolved?)))
              (fn [file-id] [::user-items/file-user-item file-id]))

;; Whether the user gets notified of all comments on the board. Original: Uje.
(flow/reg-sub ::following?
              (fn [ui _file-id] (boolean (file-comments-setting ui :follow?)))
              (fn [file-id] [::user-items/file-user-item file-id]))

(flow/reg-sub ::all-threads
              ;; Every thread of the board, resolved ones too.
              (fn [children _vk] (vec (threads-in children)))
              ;; (The board's comments alone: typing into a note doesn't run this.)
              (fn [vk] [:items.state/children-of-kind (:file-id vk) :comment nil]))

(flow/reg-sub ::threads
              (fn [{:keys [threads hidden? show-resolved? open]} _vk]
                (if hidden? [] (visible-threads threads show-resolved? (:thread-id open))))
              (fn [vk] {:threads [::all-threads vk] :hidden? [::badges-hidden? (:file-id vk)]
                        :show-resolved? [::show-resolved? (:file-id vk)] :open [::open]}))

(defn- text->content
  "The blocks of comment text: a paragraph for each line; blocks given as
  they are (a reply that quotes has a quote block)."
  [text]
  (if (string? text)
    (mapv (fn [line] (if (seq line) [:p line] [:p])) (str/split text #"\n" -1))
    (vec text)))

(defn- new-comment [db board-id attached-to-id text & {:keys [root? pos]}]
  (let [user-id (flow/sub db :account.state.user/user-id)
        now (transit/now)]
    {:item-id (random-uuid) :parent-id board-id :item-type :comment :access :readwrite :owned? true :created now
     :data (cond-> {:content (text->content text) :draft-content nil
                    :published now :user-id user-id}
             attached-to-id (assoc :attached-to-id attached-to-id)
             ;; (A cell's comment has no :rpos.)
             (and root? attached-to-id (not (table-comment/cell-target? db attached-to-id))) (assoc :rpos nil)
             pos (assoc :pos pos))}))

(defn start-comment
  "Opens the comment box of `object-id`: its thread, or a box for the first
  comment of a new one. Original: the context bar's Add comment (eN)."
  [db vk object-id]
  (let [thread (thread-for-object-in (items/children db (:file-id vk)) object-id)]
    (-> (cond-> db
          ;; (A table keeps its selected cell while the cell is commented on.)
          (not (table-comment/cell-target? db object-id)) (selection/unselect-objects vk))
        (assoc ::open {:object-id object-id :thread-id (:item-id thread) :reply? (some? thread)})
        load-recipients)))

(flow/reg-event ::start-comment start-comment)

(defn toggle-badges
  "Shows or hides the comment badges of the board, for the user. With
  :show-snackbar? it says which, and how to undo. Original: GZh."
  [db file-id & {:keys [show-snackbar?]}]
  (let [hidden? (flow/sub db ::badges-hidden? file-id)
        db (ops/update-item db file-id assoc-in [:data :hide-comments] (not hidden?))]
    (if show-snackbar?
      (snackbar/show-snackbar db {:title (str "Comments " (if hidden? "Shown" "Hidden")) :duration :long
                                  :description [:span "Press " [shortcut/shortcut "shift-alt-c"] " to undo."]})
      db)))

(flow/reg-event ::toggle-badges toggle-badges)

(defmethod tool/pri-tool :comment [k]
  ;; Original: the tool description of :comment (wR). Always available (comments
  ;; are no board objects, so the plan's object limit does not stop them).
  {:key k :type :comment :icon :comment-outline-20 :tooltip "Add comment" :shortcut ["C"]
   :always-available? true :no-object-select? true
   :cursor "url('/s/images/cursor-comment_51d19d4d793b02f69350b82630a46e60.svg') 8 20, auto"})

(declare start-free-comment)

(defn add-or-select-comment
  "Opens the comment on object `object-id`, or a box for the first one; with no
  object, on the board point `pos`. Original: J5 (add-or-select-comment)."
  [db vk object-id pos]
  (if object-id (start-comment db vk object-id) (start-free-comment db vk pos)))

(flow/reg-event ::add-or-select-comment add-or-select-comment)

(defn comment-target
  "The object a comment placed at board point `pos` goes on: the topmost object
  there. Original: the comment tool's target (Q1j, set by p6 as the pointer moves)."
  [db vk pos]
  (when-let [o (hover/top-object-at db (:file-id vk) pos (complement hover/group?))]
    (or (model/sub-object-target o pos) (:item-id o))))

(defmethod tool-views/tool-mouse-down :comment [_ vk ^js e]
  ;; A press with the comment tool puts the tool away and opens a comment on the
  ;; object under it, or at the point. Original: meh :comment.
  (when (zero? (.-button e))
    (let [db @flow/app-db
          pos (flow/sub db ::viewport/window->board-pos vk {:x (.-pageX e) :y (.-pageY e)})
          target (comment-target db vk pos)]
      (flow/dispatch-sync :board.tool.state/unselect-tool)
      (flow/dispatch :board.comment.state/add-or-select-comment vk target pos)
      (.preventDefault e)
      (.stopPropagation e)))
  nil)

(defn start-free-comment
  "Opens the box of a first comment placed at `pos` on the board, on no
  object. Original: the comment tool's click and add-comment's shortcut."
  [db vk pos]
  (-> (selection/unselect-objects db vk)
      (assoc ::open {:object-id nil :pos pos :thread-id nil :reply? false})))

(flow/reg-event ::start-free-comment start-free-comment)

(defn open-thread
  "Opens the thread started by comment `root-id`."
  [db root-id]
  (let [root (items/get-item db root-id)]
    (-> db
        (assoc ::open {:object-id (get-in root [:data :attached-to-id]) :pos (get-in root [:data :pos])
                       :thread-id root-id :reply? false})
        (flow/dispatch-next :common.comment.state.read-cursor/set-read-cursor (:parent-id root) root-id)
        load-recipients)))

(flow/reg-event ::open-thread open-thread)

(defn close
  "Closes the comment box, dropping what was typed."
  [db]
  (dissoc db ::open))

(flow/reg-event ::close close)

(defn start-reply [db] (assoc-in db [::open :reply?] true))

(flow/reg-event ::start-reply start-reply)

(defn cancel
  "Drops the reply or edit being written; the box of a first comment closes."
  [db]
  (if (get-in db [::open :thread-id])
    (update db ::open assoc :reply? false :editing nil :quote nil)
    (close db)))

(flow/reg-event ::cancel cancel)

(defn start-quote
  "Opens the reply box of the open thread with `comment-id`'s text quoted.
  Original: the comment menu's Quote reply."
  [db comment-id]
  (if-let [c (items/get-item db comment-id)]
    (let [parent (items/get-item db (get-in c [:data :attached-to-id]))
          root-id (if (comment-item? parent) (:item-id parent) (:item-id c))]
      (update db ::open #(-> (assoc % :reply? true :editing nil :quote (content->text (get-in c [:data :content])))
                             (update :thread-id (fn [t] (or t root-id))))))
    db))

(flow/reg-event ::start-quote start-quote)

(defn start-edit [db comment-id] (assoc-in db [::open :editing] comment-id))

(flow/reg-event ::start-edit start-edit)

(defn- journaled?
  "Whether comment `c` is on the board (or page) that is open, whose undo
  takes it back; the discussion of a task's page is on its board, which isn't."
  [db c]
  (= (:parent-id c) (flow/sub db :items.state.select/item-id)))

(defn- save!
  "Saves comment item `c`, journaled so that undo takes it back when its
  board is the open item."
  [db c]
  (if (journaled? db c) (upd/update-object db c) (items/upsert-item-and-sync db c)))

(defn- checkpoint
  "Closes what the last comment action changed into an undo checkpoint."
  [db c operation]
  (if (journaled? db c)
    (flow/dispatch-next db :board.undo.state/reg-checkpoint :operation operation)
    db))

(defn- blank-content? [content]
  (if (string? content)
    (str/blank? content)
    (str/blank? (content->text content))))

(defn send-comment
  "Adds the first comment of a thread on the open object, or a reply to the
  open thread. Original: the comment editor's save."
  [db vk text]
  (let [{:keys [object-id thread-id pos]} (::open db)
        board-id (:file-id vk)]
    (if (or (blank-content? text) (and (nil? object-id) (nil? pos)))
      db
      (let [c (if thread-id
                (new-comment db board-id thread-id text)
                (new-comment db board-id object-id text :root? true :pos (when-not object-id pos)))]
        (cond-> (-> (save! db c)
                    (assoc ::open {:object-id object-id :pos pos :thread-id (or thread-id (:item-id c)) :reply? false})
                    (checkpoint c :undo/add-comment))
          (not thread-id) (flow/dispatch-next :common.comment.state.read-cursor/set-read-cursor board-id (:item-id c)))))))

(flow/reg-event ::send send-comment)

(defn edit-comment
  [db comment-id text]
  (let [c (items/get-item db comment-id)]
    (if (or (nil? c) (blank-content? text))
      db
      (-> (save! db (assoc-in c [:data :content] (text->content text)))
          (update ::open dissoc :editing)
          (checkpoint c :undo/edit-comment)))))

(flow/reg-event ::edit edit-comment)

(defn resolve-thread [db root-id]
  (if-let [root (items/get-item db root-id)]
    (-> (save! db (assoc-in root [:data :resolved] (transit/now)))
        (checkpoint root :undo/resolve-comment))
    db))

(flow/reg-event ::resolve resolve-thread)

(defn reopen-thread [db root-id]
  (if-let [root (items/get-item db root-id)]
    (-> (save! db (update root :data dissoc :resolved))
        (checkpoint root :undo/reopen-comment))
    db))

(flow/reg-event ::reopen reopen-thread)

(defn delete-comment
  "Deletes a comment; deleting a thread's first comment deletes the thread."
  [db vk comment-id]
  (let [c (items/get-item db comment-id)
        replies (replies-in (items/children db (:file-id vk)) comment-id)
        now (transit/now)
        db (reduce (fn [db x] (save! db (assoc x :deleted now))) db (cons c replies))
        db (checkpoint db c :undo/delete-comment)]
    (if (= comment-id (get-in db [::open :thread-id]))
      (close db)
      db)))

(flow/reg-event ::delete delete-comment)

(flow/reg-sub ::replies
              ;; The replies of the thread started by comment `root-id`, oldest first.
              (fn [children _vk root-id] (vec (replies-in children root-id)))
              (fn [vk _root-id] [::children vk]))

(flow/reg-sub ::object
              ;; (The object a part's comments are on is the compound.)
              (fn [children _board-id item-id] (model/target-object children item-id))
              (fn [board-id _] [:items.state/parent-children board-id]))

;; ---------------------------------------------------------------------------
;; Where badges are, and clusters of them

(defn- thread-head [children root]
  (let [object-id (get-in root [:data :attached-to-id])
        object (model/target-object children object-id)
        at (anchor object (:data root))]
    (when at {:id (:item-id root) :object-id (when object object-id) :pos at})))

(flow/reg-sub ::heads
              ;; The visible threads that have a place on the board, as the clusters see them.
              (fn [{:keys [children threads]} _vk] (vec (keep #(thread-head children %) threads)))
              (fn [vk] {:children [::children vk] :threads [::threads vk]}))

(flow/reg-sub ::clusters
              ;; Original: free-standing-clusters with the object clusters, merged (ZZh).
              (fn [{:keys [heads zoom children]} _vk]
                (cluster/clusters heads zoom
                                  (fn [object-id]
                                    (when-let [o (model/target-object children object-id)]
                                      (anchor o {:attached-to-id object-id})))))
              (fn [vk] {:heads [::heads vk] :zoom [::viewport/zoom vk] :children [::children vk]}))

(flow/reg-sub ::cluster-of
              ;; The cluster holding thread `id`, if any. Original: Hxk (clustered-comment?) / ejk.
              (fn [clusters _vk id] (cluster/cluster-of clusters id))
              (fn [vk _] [::clusters vk]))

;; The cluster the user opened (its id), or nil. Original: expanded-cluster-id (drl).
(flow/reg-sub ::expanded-cluster-id ::expanded-cluster)

(defn expand-cluster
  "Original: focus-cluster / expand (ytl)."
  [db cluster-id]
  (assoc db ::expanded-cluster cluster-id))

(flow/reg-event ::expand-cluster expand-cluster)

(defn click-cluster
  "A click on a cluster's badge: its threads' badges are zoomed in on so they
  part, or, when they sit on one spot, it opens to a column of them. Original:
  p_h (with o_h zooming and n_h the test of the spot)."
  [db vk cluster-id]
  (let [c (some #(when (= cluster-id (:id %)) %) (flow/sub db ::clusters vk))
        heads (filter #(contains? (:ids c) (:id %)) (flow/sub db ::heads vk))
        xs (map (comp :x :pos) heads) ys (map (comp :y :pos) heads)
        spread (if (seq heads) (max (- (apply max xs) (apply min xs)) (- (apply max ys) (apply min ys))) 0)
        zoom (flow/sub db ::viewport/zoom vk)]
    (cond (nil? c) db
          ;; Badges on one spot (nearer than a quarter of a badge) can't part: open the column.
          (< spread (* 2 (cluster/badge-size 0.25))) (expand-cluster db cluster-id)
          :else (let [pad (* 60 zoom)
                      r {:x (- (apply min xs) pad) :y (- (apply min ys) pad)
                         :width (+ spread (* 2 pad)) :height (+ spread (* 2 pad))}]
                  (viewport/zoom-to-rect db vk r)))))

(flow/reg-event ::click-cluster click-cluster)

(defn collapse-cluster
  "Original: collapse-cluster (U_k)."
  [db]
  (dissoc db ::expanded-cluster))

(flow/reg-event ::collapse-cluster collapse-cluster)

(flow/reg-sub ::cluster-expanded?
              ;; A cluster shows its threads while it is open or one of them is. Original: r_h.
              (fn [{:keys [expanded-id open]} _vk cluster]
                (or (= expanded-id (:id cluster)) (contains? (:ids cluster) (:thread-id open))))
              (fn [_vk _] {:expanded-id [::expanded-cluster-id] :open [::open]}))

(flow/reg-sub ::unread-count
              (fn [{:keys [children read-at me]} _vk root-id]
                (let [root (get children root-id)]
                  (if root (unread-count root (replies-in children root-id) read-at me) 0)))
              (fn [vk root-id]
                {:children [::children vk] :me [:account.state.user/user-id]
                 :read-at [::read-at (:file-id vk) root-id]}))

(flow/reg-sub ::read-at
              (fn [ui _file-id root-id] (get-in ui [:data :comments :read root-id]))
              (fn [file-id _] [::user-items/file-user-item file-id]))

;; ---------------------------------------------------------------------------
;; Focusing a thread (a link, a notification, the comments panel)

(defn focus-comment
  "Opens thread `root-id` and brings its badge and box into view: zoomed to
  100% first, unless it comes from the comments panel. Original: AZh."
  [db vk root-id & {:keys [from-sidebar?]}]
  (if-let [root (items/get-item db root-id)]
    (let [children (items/children db (:file-id vk))
          db (cond-> db (not from-sidebar?) (viewport/set-zoom vk 1))
          zoom (flow/sub db ::viewport/zoom vk)
          at (anchor (model/target-object children (get-in root [:data :attached-to-id])) (:data root))
          db (open-thread db root-id)]
      (if at
        ;; The badge and the box beside it (400 wide).
        (viewport/scroll-rect-into-view db vk {:x (- (:x at) (cluster/badge-size zoom)) :y (- (:y at) (cluster/badge-size zoom))
                                               :width (* zoom 450) :height (* zoom 300)})
        db))
    db))

(flow/reg-event ::focus-comment focus-comment)

(defn focus-thread
  "Focuses thread `root-id` in the focused board's viewport. Original: the
  focus of a comment link (focus-selected-item) and of a notification."
  [db root-id]
  (let [vk (flow/sub db ::viewport/focused-pane-viewport-key)
        root (items/get-item db root-id)]
    (if (and vk root (= (:file-id vk) (:parent-id root)))
      (focus-comment db vk root-id)
      (open-thread db root-id))))

(flow/reg-event ::focus-thread focus-thread)

(defn focus-selected
  "The board opens on the thread that was open (a comment link names it):
  it is focused. Original: focus-selected-item (D6h)."
  [db vk]
  (let [{:keys [thread-id]} (::open db)
        root (when thread-id (items/get-item db thread-id))]
    (if (and root (= (:file-id vk) (:parent-id root)))
      (focus-comment db vk thread-id)
      db)))

(flow/reg-event ::focus-selected focus-selected)

;; ---------------------------------------------------------------------------
;; The user's settings for a board's comments

(defn- set-file-comment-setting [db file-id k v]
  (if-let [item (flow/sub db ::user-items/file-user-item file-id)]
    (user-items/assoc-in-user-item-data db item [:comments k] v)
    db))

(defn set-show-resolved
  "Shows or hides the resolved comments of the board. Original: Tje."
  [db file-id show?]
  (set-file-comment-setting db file-id :show-resolved? (boolean show?)))

(flow/reg-event ::set-show-resolved set-show-resolved)

(defn set-following
  "Turns on or off the notifications for all comments of the board. Original:
  Vje; the server tells the user of each comment while it is on."
  [db file-id follow?]
  (when (api/server-mode?)
    (-> (api/call! "notifications.follow-board" {:board-id file-id :flag (boolean follow?)})
        (.catch (fn [_] nil))))
  (set-file-comment-setting db file-id :follow? (boolean follow?)))

(flow/reg-event ::set-following set-following)

;; ---------------------------------------------------------------------------
;; The comments panel

(flow/reg-sub ::panel-open? (fn [db file-id] (boolean (get-in db [::panel file-id]))))

(defn open-panel [db file-id] (assoc-in db [::panel file-id] true))
(defn close-panel [db file-id] (update db ::panel dissoc file-id))
(flow/reg-event ::open-panel open-panel)
(flow/reg-event ::close-panel close-panel)
(flow/reg-event ::toggle-panel
                (fn [db file-id] (if (flow/sub db ::panel-open? file-id) (close-panel db file-id) (open-panel db file-id))))

(flow/reg-sub ::panel-threads
              ;; The threads the panel lists, oldest first: resolved ones when shown. Original: Exd.
              (fn [{:keys [threads show-resolved?]} _file-id]
                (vec (remove #(and (resolved? %) (not show-resolved?)) threads)))
              (fn [file-id] {:threads [::all-threads {:file-id file-id}] :show-resolved? [::show-resolved? file-id]}))

;; ---------------------------------------------------------------------------
;; Discussions: the threads on an item that isn't a board object (a task, a
;; doc page), which are written in place on its page.

(flow/reg-sub ::threads-of
              ;; The threads attached to item `attached-to-id`, oldest first.
              (fn [children _parent-id attached-to-id]
                (vec (filter #(= attached-to-id (get-in % [:data :attached-to-id])) (threads-in children))))
              (fn [parent-id _] [:items.state/parent-children parent-id]))

(defn reply
  "Adds a reply to thread `root-id`, on the board or page `vk` names."
  [db vk root-id text]
  (if (or (blank-content? text) (nil? (items/get-item db root-id)))
    db
    (let [c (new-comment db (:file-id vk) root-id text)]
      (-> (save! db c)
          (checkpoint c :undo/add-comment)
          (flow/dispatch-next :common.comment.state.read-cursor/set-read-cursor (:file-id vk) root-id)))))

(flow/reg-event ::reply reply)

(defn comment-on
  "Starts a thread on item `attached-to-id` (a task, a page) with `text`."
  [db vk attached-to-id text]
  (if (blank-content? text)
    db
    (let [c (new-comment db (:file-id vk) attached-to-id text :root? true)]
      (-> (save! db c)
          (checkpoint c :undo/add-comment)
          (flow/dispatch-next :common.comment.state.read-cursor/set-read-cursor (:file-id vk) (:item-id c))))))

(flow/reg-event ::comment-on comment-on)
