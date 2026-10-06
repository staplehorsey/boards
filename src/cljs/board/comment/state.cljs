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
  TODO(port): clusters of badges where threads overlap, mentions, the comment
  sidebar, undo of comments, and notifications (server)."
  (:require [account.state.user]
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
            [board.hover.state :as hover]
            [board.selection.state :as selection]
            [board.tool.state :as tool]
            [board.tool.views :as tool-views]
            [board.viewport.state :as viewport]
            [items.state.select]
            [uni.flow :as flow]))

(defn open-item-id
  "What the open comment box is about: its thread, else its object."
  [db]
  (let [{:keys [thread-id object-id]} (::open db)]
    (or thread-id object-id)))

(defn- load-recipients
  "Asks (next) for the recipients of the open comment."
  [db]
  (flow/dispatch-next db :common.comment.state.recipients/load-attached-to-recipients (open-item-id db)))

(defn comment-item? [item] (= :comment (:item-type item)))

(defn- published-ms [c]
  (let [t (get-in c [:data :published])]
    (if (and t (.-getTime ^js t)) (.getTime ^js t) 0)))

(defn comments-in
  "The live comments among `children` (a map of the board's items), oldest
  first."
  [children]
  (->> (vals children)
       (filter #(and (comment-item? %) (not (:deleted %))))
       (sort-by (juxt published-ms (comp str :item-id)))))

(defn threads-in
  "The first comments of the threads: those attached to an object or a
  point, not to a comment."
  [children]
  (let [all (comments-in children)
        ids (set (map :item-id all))]
    (remove #(contains? ids (get-in % [:data :attached-to-id])) all)))

(defn replies-in
  "The replies of the thread started by comment `root-id`, oldest first."
  [children root-id]
  (filter #(= root-id (get-in % [:data :attached-to-id])) (comments-in children)))

(defn resolved? [root] (some? (get-in root [:data :resolved])))

(defn thread-for-object-in
  "The first thread on object `object-id`."
  [children object-id]
  (first (filter #(= object-id (get-in % [:data :attached-to-id])) (threads-in children))))

;; What is open: {:object-id the object commented on, :thread-id its thread
;; (nil while its first comment is being written), :reply? whether a reply
;; is being written, :editing the comment being edited}.
(flow/reg-sub ::open ::open)

(flow/reg-sub ::children
              (fn [children _vk] children)
              (fn [vk] [:items.state/parent-children (:file-id vk)]))

(flow/reg-sub ::badges-hidden?
              ;; Whether the user hides the comment badges of board `file-id`: its item's
              ;; :hide-comments. Original: exd (with Epe), the :hide-badges? of Kxd.
              (fn [item _file-id] (boolean (get-in item [:data :hide-comments])))
              (fn [file-id] [::items/item file-id]))

(flow/reg-sub ::threads
              (fn [{:keys [children hidden?]} _vk] (if hidden? [] (vec (threads-in children))))
              (fn [vk] {:children [::children vk] :hidden? [::badges-hidden? (:file-id vk)]}))

(defn- text->content
  "The blocks of comment text: a paragraph for each line; blocks given as
  they are (a reply that quotes has a quote block)."
  [text]
  (if (string? text)
    (mapv (fn [line] (if (seq line) [:p line] [:p])) (str/split text #"\n" -1))
    (vec text)))

(defn content->text
  "The plain text of comment content."
  [content]
  (str/join "\n" (map (fn [[_ & nodes]] (apply str (filter string? nodes))) content)))

(defn- new-comment [db board-id attached-to-id text & {:keys [root? pos]}]
  (let [user-id (flow/sub db :account.state.user/user-id)
        now (transit/now)]
    {:item-id (random-uuid) :parent-id board-id :item-type :comment :access :readwrite :owned? true :created now
     :data (cond-> {:content (text->content text) :draft-content nil
                    :published now :user-id user-id}
             attached-to-id (assoc :attached-to-id attached-to-id)
             (and root? attached-to-id) (assoc :rpos nil)
             pos (assoc :pos pos))}))

(defn start-comment
  "Opens the comment box of `object-id`: its thread, or a box for the first
  comment of a new one. Original: the context bar's Add comment (eN)."
  [db vk object-id]
  (let [thread (thread-for-object-in (items/children db (:file-id vk)) object-id)]
    (-> (selection/unselect-objects db vk)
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
  (:item-id (hover/top-object-at db (:file-id vk) pos (complement hover/group?))))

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
    (update db ::open assoc :reply? true :editing nil :quote (content->text (get-in c [:data :content])))
    db))

(flow/reg-event ::start-quote start-quote)

(defn start-edit [db comment-id] (assoc-in db [::open :editing] comment-id))

(flow/reg-event ::start-edit start-edit)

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
        (cond-> (-> (items/upsert-item-and-sync db c)
                    (assoc ::open {:object-id object-id :pos pos :thread-id (or thread-id (:item-id c)) :reply? false}))
          (not thread-id) (flow/dispatch-next :common.comment.state.read-cursor/set-read-cursor board-id (:item-id c)))))))

(flow/reg-event ::send send-comment)

(defn edit-comment
  [db comment-id text]
  (let [c (items/get-item db comment-id)]
    (if (or (nil? c) (blank-content? text))
      db
      (-> (items/upsert-item-and-sync db (assoc-in c [:data :content] (text->content text)))
          (update ::open dissoc :editing)))))

(flow/reg-event ::edit edit-comment)

(defn resolve-thread [db root-id]
  (if-let [root (items/get-item db root-id)]
    (items/upsert-item-and-sync db (assoc-in root [:data :resolved] (transit/now)))
    db))

(flow/reg-event ::resolve resolve-thread)

(defn reopen-thread [db root-id]
  (if-let [root (items/get-item db root-id)]
    (items/upsert-item-and-sync db (update root :data dissoc :resolved))
    db))

(flow/reg-event ::reopen reopen-thread)

(defn delete-comment
  "Deletes a comment; deleting a thread's first comment deletes the thread."
  [db vk comment-id]
  (let [c (items/get-item db comment-id)
        replies (replies-in (items/children db (:file-id vk)) comment-id)
        now (transit/now)
        db (reduce (fn [db x] (items/upsert-item-and-sync db (assoc x :deleted now))) db (cons c replies))]
    (if (= comment-id (get-in db [::open :thread-id]))
      (close db)
      db)))

(flow/reg-event ::delete delete-comment)

(flow/reg-sub ::replies
              ;; The replies of the thread started by comment `root-id`, oldest first.
              (fn [children _vk root-id] (vec (replies-in children root-id)))
              (fn [vk _root-id] [::children vk]))

(flow/reg-sub ::object
              (fn [children _board-id item-id] (get children item-id))
              (fn [board-id _] [:items.state/parent-children board-id]))
