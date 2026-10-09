(ns board.plan.task.state
  "The card tool of the card mode, and the cards it adds. Original:
  main.js:473886, :board.plan.task.state/select-task-tool, and the card
  creation Oxf/Pxf (main.js:273190-273260).
  A card is a board object of type :task, with a :task item (its title) in
  the board's task container; the object keeps a copy of both in :task-ref
  and :task-container-ref.
  The title is edited as the card's text while the card is open, and the task
  item's :nodes are then edited to match (`object/edit-nodes`): the characters not
  touched keep their keys, as the original's node edits do; the card keeps no
  text of its own afterwards."
  (:require [account.state.user]
            [clojure.string :as str]
            [app.transit :as transit]
            [board.clipboard.state :as clipboard]
            [board.comment.state :as comment-state]
            [board.contextbar.state.frame :as frame]
            [board.editor.state :as editor]
            [board.editor.views :as editor-views]
            [board.input.state]
            [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.canvas.events :as events]
            [board.canvas.views.overlay :as overlay]
            [board.object.state.add :as object-add]
            [board.object.state.del]
            [board.selection.state :as selection]
            [board.undo.state :as undo]
            [items.url :as url]
            [red.router :as router]
            [board.group.object.state :as group-object]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.object.render :as render]
            [board.plan.task.object :as object]
            [board.selection.views :as selection-views]
            [board.text.layout :as layout]
            [board.text.state :as text]
            [board.tool.state :as tool]
            [board.tool.views :as tool-views]
            [board.viewport.state :as viewport]
            [file.model :as file]
            [items.model :as model]
            [items.state :as items]
            [items.state.ops]
            [red.hooks :as hooks]
            [uni.core.str-index]
            [theme.model :as theme-model]
            [theme.model.token :as token]
            [theme.state.token]
            [task.state.index :as task-index]
            [theme.state]
            [uni.flow :as flow :refer [<sub]]))

(defmethod tool/pri-tool :task [k]
  {:key k :type :task :icon :obj-card-outline-20 :tooltip "Add card" :shortcut ["A"] :cursor add/crosshair-cursor
   :no-object-select? true})

(flow/reg-event ::select-task-tool (fn [db & {:as opts}] (add/select-placement-tool db :task opts)))

(def card-colors
  "The colors the card tool offers, before the theme's custom ones. Original: $Eg."
  [:blue :whimsy-blue :dark-purple :purple :green :dark-green :brown :pale-red :red :orange :yellow])

(flow/reg-sub ::last-color ::last-color)
(flow/reg-sub ::active-color (fn [color] (or color :blue)) [::last-color])
(flow/reg-sub ::tool-colors
              ;; The card tool's swatches: the colors then the theme's custom ones.
              (fn [ordered] (into card-colors (remove (set theme-model/picker-colors)) ordered))
              (fn [file-id] [:theme.state/picker-colors-ordered file-id]))

(defn set-last-color
  "The color the card tool places cards in. Original: Jxf (:last-color)."
  [db color]
  (assoc db ::last-color color))

(flow/reg-event ::set-last-color set-last-color)

(defmethod add/new-object-data :task [_ db]
  {:object-type :task
   :autosize true
   :size object/default-size
   :style {:color (or (::last-color db) :blue)}
   :group-type nil
   :v 91
   :rect {:width object/card-width :height (object/card-height object/default-size)}})

;; A card's text size is its size.
(defmethod text/supported-text-sizes :task [_] [:xs :s :m :l0])
(defmethod text/set-font-size :task [o size] (assoc-in o [:data :size] size))

(defmethod model/item-label :task [item] (get-in item [:data :title]))

;; A card is placed with a click or by dragging out its width; it opens for
;; its title.
(defmethod add-views/edit-on-add? :task [_] true)
(defmethod add-views/resizable-height? :task [_] false)

(defmethod tool-views/tool-mouse-move :task [db _ vk info] (add-views/update-placeholder-pos db vk info))
(defmethod tool-views/tool-mouse-leave :task [db _ _ _] (add-views/preadd-leave-canvas db))
(defmethod tool-views/tool-mouse-down :task [_ vk e] (add-views/start-placement! vk e))

(defn- title-of
  "The text of the card object `object`."
  [object]
  (->> (sort-by (comp str :idx val) (get-in object [:data :content]))
       (map (comp layout/block-text val))
       (apply str)))

(defn- tags-of
  "The tags of `task` that are still there: [{:item-id :label :icon-name}]."
  [db task]
  (vec (keep (fn [id]
               (when-let [t (items/get-item db id)]
                 (when-not (:deleted t)
                   {:item-id id :label (get-in t [:data :label]) :icon-name (get-in t [:data :icon-name])})))
             (get-in task [:data :tag-ids]))))

(defn- task-ref
  "What the object keeps of its task item `task`."
  [db task]
  (let [{:keys [title card-color follower-ids archived? nodes description]} (:data task)]
    {:item-id (:item-id task) :parent-id (:parent-id task) :ref-type :task
     :item-slug (model/item-slug task) :title title :card-color card-color :icon-color :silver :icon-name :todo
     :embeddable? true :deleted? (boolean (:deleted task)) :archived? (boolean archived?)
     :description? (object/description? description) :tags (tags-of db task) :completion (object/completion description)
     :followers follower-ids :comments nil :assigned-to (get-in task [:data :assigned-to]) :status {}
     :updated-from nil :stag nil :nodes nodes :created (:created task)
     :thumbnail-path (str "/thumbnail?item-id=" (model/short-id (:item-id task)) "&version-id=")}))

(defn- task-container-ref [container-id board-id]
  {:item-id container-id :parent-id board-id :title nil :nodes nil
   :ref-type :task-container :statuses nil :icon-name nil
   :icon-color :dark-purple :item-slug (model/short-id container-id)})

(defn add-embedded-task
  "Shows the task item `task`, which is on another board, as a card on the
  board of viewport `vk`: in the middle of the view, or at `pos` (a board
  point), selected. The card is a view of the task, not a copy: its
  :task-ref names the task and its :task-container-ref the board the task is
  on, which the card says (\"Embedded task from\"). Original: the task
  reference a pasted task link makes (task.state.index)."
  [db vk task & {:keys [pos]}]
  (let [file-id (:file-id vk)
        container (items/get-item db (:parent-id task))
        card (-> (add/new-object db {:type :task} file-id)
                 (assoc-in [:data :task-ref] (task-ref db task))
                 (assoc-in [:data :task-container-ref] (task-container-ref (:item-id container) (:parent-id container)))
                 (cond-> (get-in task [:data :card-color]) (assoc-in [:data :style :color] (get-in task [:data :card-color]))))
        {:keys [width height]} (get-in card [:data :rect])
        center (or pos (flow/sub db ::viewport/visible-canvas-center vk))
        at (add/snap-point db vk {:x (- (:x center) (/ width 2)) :y (- (:y center) (/ height 2))} (:item-id card))
        card (-> card
                 (assoc-in [:data :rect] (merge (get-in card [:data :rect]) at))
                 (->> (#(render/render-object % (placeholder/render-context db file-id)))))
        db (object-add/add-object db card)]
    (-> (selection/select-object db vk (get-in db [:items file-id :woc :items (:item-id card)]))
        (undo/reg-checkpoint))))

(flow/reg-event ::add-embedded-task add-embedded-task)

(defn- sibling-orders
  "The order of the cards already in the container."
  [db container-id]
  (keep #(first (get-in % [:data :order])) (vals (items/children db container-id))))

(defn- new-task [db object container-id order & [title-suffix]]
  (let [user-id (flow/sub db :account.state.user/user-id)
        ;; A copy of a card has no text of its own: it takes its source's title (and, from a copy
        ;; of the card, the suffix " (copy)").
        title (str (or (not-empty (title-of object)) (get-in object [:data :task-ref :title]) "") title-suffix)]
    {:item-id (random-uuid) :parent-id container-id :item-type :task :created (transit/now) :access :readwrite
     :data {:title title :nodes (object/title-nodes title)
            :card-color (get-in object [:data :style :color])
            :description? false :follower-ids (set (keep identity [user-id]))
            :order [order]}}))

(defn attach-task-item
  "Gives the card object `item-id` of board `board-id` its task item in the
  board's task container: `order` puts it before (:first) or after the
  other cards."
  [db board-id item-id & {:keys [order title-suffix] :or {order :last}}]
  (let [board (items/get-item db board-id)
        container-id (file/task-container-id board)
        object (get-in db (items/item-path board-id item-id))]
    (if-let [_ (some->> container-id (items/get-item db))]
      (let [orders (sibling-orders db container-id)
            n (cond (empty? orders) 0
                    (= :first order) (dec (apply min orders))
                    :else (inc (apply max orders)))
            task (new-task db object container-id n title-suffix)
            db (items/upsert-item-and-sync db task)]
        (upd/update-object db (-> object
                                  (assoc-in [:data :task-ref] (task-ref db task))
                                  (assoc-in [:data :task-container-ref] (task-container-ref container-id board-id)))))
      db)))

;; Copying, pasting or duplicating a card gives the copy a task item of its own
;; (a copy of the title and colour), so editing one leaves the other alone.
(hooks/add-hook ::clipboard/did-add-copies ::attach-copied-tasks
                (fn [db copies file-id]
                  (reduce (fn [db c]
                            (if (= :task (get-in c [:data :object-type]))
                              (attach-task-item db file-id (:item-id c) :order :first :title-suffix " (copy)")
                              db))
                          db copies)))

(defmethod placeholder/after-add-placeholder :task [db object]
  (attach-task-item db (:parent-id object) (:item-id object)))

(defmethod editor/prepare-for-editing :task [object]
  (if (seq (get-in object [:data :content]))
    object
    (assoc-in object [:data :content]
              (or (object/title-content (get-in object [:data :task-ref :title])) (add/template-block :task)))))

(defmethod editor/after-finish-editing :task [db object]
  (let [task-id (get-in object [:data :task-ref :item-id])
        ;; The card keeps no text of its own: it is the task item's title.
        bare #(update % :data dissoc :content :marks :only-block-tag)]
    (if-let [task (some->> task-id (items/get-item db))]
      (let [task (-> task (assoc-in [:data :nodes] (object/edit-nodes (get-in task [:data :nodes]) (get-in task [:data :title]) (title-of object))) (assoc-in [:data :title] (title-of object)))
            db (items/upsert-item-and-sync db task)
            ctx (placeholder/render-context db (:parent-id object))]
        (upd/update-object db (-> object bare (assoc-in [:data :task-ref] (task-ref db task)) (render/render-object ctx))))
      db)))

;; Editing a card's title: the text sits inside the card's paddings.
(defmethod editor-views/text-style :task [object]
  (let [size (object/card-size object)
        {:keys [top left right bottom]} (object/padding size)]
    {:font-size (:font (object/sizes size)) :align :left
     :padding {:top top :right right :bottom bottom :left left}}))

(defn- input-outline
  "A card being edited is drawn as an input: a white tile with the card's
  color as its border. Original: ilh."
  [vk object]
  (let [color (object/card-color object)
        {:keys [x y width height]} (get-in object [:data :rect])]
    [:g [:rect {:x (inc x) :y (inc y) :width (- width 2) :height (- height 2) :rx 3 :ry 3 :stroke-width 2
                :stroke (<sub :theme.state.token/theme-csscol (:file-id vk) :card-bg color)
                :fill (<sub :theme.state.token/theme-csscol (:file-id vk) :card-input-bg color)}]]))

;; Original: uLg for :task.
(defmethod selection-views/object-selection* :task [vk object]
  (if (<sub :board.input.state/is-input-object-id? (:item-id object) vk)
    [input-outline vk object]
    [:g ((get-method selection-views/object-selection* :default) vk object)]))

;; A double click on empty canvas in the cards mode adds a card there, which
;; opens for its title. Original: seh :tasks (Sxf).
(defn- add-card-on-board
  "Adds a card at `pos` (snapped), which opens for its title; `color` if given."
  [db vk pos & [color]]
  (let [card (cond-> (add/new-object db {:type :task} (:file-id vk))
               color (assoc-in [:data :style :color] color))
        pos (add/snap-point db vk pos (:item-id card))
        card (assoc-in card [:data :rect] (merge (get-in card [:data :rect]) pos))]
    (-> (placeholder/update-placeholder-object db card :visible? false)
        (add-views/add-finish vk))))

(flow/reg-event ::add-card-at
                (fn [db vk page-xy]
                  (add-card-on-board db vk (flow/sub db ::viewport/window->board-pos vk page-xy))))

(def ^:private card-gap "How far a card added beside another sits from it. Original: Qxf." 24)

(flow/reg-event ::add-card-beside
                ;; A card to the right of card `id` (or below it with `:bottom`), in its
                ;; color. Original: Rxf.
                (fn [db vk id & [direction]]
                  (when-let [card (get-in db (items/item-path (:file-id vk) id))]
                    (let [{:keys [x y width height]} (get-in card [:data :rect])
                          pos (if (= :bottom direction)
                                {:x x :y (+ y height card-gap)}
                                {:x (+ x width card-gap) :y y})]
                      (add-card-on-board db vk pos (get-in card [:data :style :color]))))))

(defmethod overlay/canvas-double-click :tasks [vk ^js e]
  (when-not (group-object/active-group-id @flow/app-db vk)
    (flow/dispatch ::add-card-at vk {:x (.-pageX e) :y (.-pageY e)})
    true))

;; The bar of a card near the top of its stack sits higher, clear of the
;; stack's plus button. Original: F1d :task (IBh).
(defmethod frame/contextbar-alignment-rect :task [object ctx]
  (let [r ((get-method frame/contextbar-alignment-rect :default) object ctx)
        stack (when (object/in-stack? object)
                (get-in @flow/app-db (items/item-path (:parent-id object) (get-in object [:data :parent-object-id]))))
        stack-rect (get-in stack [:data :rect])]
    (if (and r stack-rect (not (< 60 (- (:y r) (:y stack-rect)))))
      (update r :y - 34)
      r)))

;; A card's color is its task item's too: choosing one on the board changes
;; the item (and the copy the object keeps of it).
(hooks/add-hook :board.object.state.upd/did-modify-object-hook ::sync-color
                (fn [db object before]
                  (let [color (get-in object [:data :style :color])
                        task-id (get-in object [:data :task-ref :item-id])
                        task (when task-id (items/get-item db task-id))]
                    (if (and before (not (:deleted object)) (= :task (get-in object [:data :object-type]))
                             task color (not= color (get-in task [:data :card-color])))
                      (let [task (assoc-in task [:data :card-color] color)
                            db (items/upsert-item-and-sync db task)]
                        (upd/update-object db (assoc-in object [:data :task-ref] (task-ref db task))))
                      db))))

;; ---------------------------------------------------------------------------
;; The task page

(defn- card-of
  "The card object of task item `task-id` on its board."
  [db task-id]
  (let [task (items/get-item db task-id)
        container (some->> (:parent-id task) (items/get-item db))
        board-id (:parent-id container)]
    (some #(when (and (= :task (get-in % [:data :object-type])) (= task-id (get-in % [:data :task-ref :item-id])) (not (:deleted %)))
             %)
          (vals (items/children db board-id)))))

(defn- update-one-card [db card f]
  (let [ctx (placeholder/render-context db (:parent-id card))]
    (upd/update-object db (render/render-object (f card) ctx))))

(defn- update-card
  "Changes the card of task `task-id` on its board with `f`, and the cards of
  it on other boards (task.state.index)."
  [db task-id f]
  (let [db (if-let [card (card-of db task-id)] (update-one-card db card f) db)]
    (reduce (fn [db {:keys [object-id file-id]}]
              (let [card (get-in db (items/item-path file-id object-id))]
                (if (and card (= :task (get-in card [:data :object-type])) (not (:deleted card)))
                  (update-one-card db card f)
                  db)))
            db
            (filter #(= task-id (:task-id %)) (task-index/references db)))))

(flow/reg-sub ::threads
              (fn [children _board-id task-id] (vec (filter #(= task-id (get-in % [:data :attached-to-id])) (comment-state/threads-in children))))
              (fn [board-id _] [:items.state/parent-children board-id]))

(defn set-title
  "Renames the card from its page: the item, and the text on the board."
  [db task-id title]
  (if-let [task (items/get-item db task-id)]
    (let [task (-> task (assoc-in [:data :nodes] (object/edit-nodes (get-in task [:data :nodes]) (get-in task [:data :title]) title)) (assoc-in [:data :title] title))
          db (items/upsert-item-and-sync db task)]
      (update-card db task-id
                   (fn [card]
                     (-> card
                         (assoc-in [:data :task-ref] (task-ref db task))
                         (update :data dissoc :content :marks :only-block-tag)))))
    db))

(flow/reg-event ::set-title set-title)

(defn set-card-color [db task-id color]
  (update-card db task-id #(assoc-in % [:data :style :color] color)))

(flow/reg-event ::set-card-color set-card-color)

(defn toggle-following [db task-id user-id]
  (if-let [task (items/get-item db task-id)]
    (let [fs (set (get-in task [:data :follower-ids]))
          task (assoc-in task [:data :follower-ids] (if (contains? fs user-id) (disj fs user-id) (conj fs user-id)))
          db (items/upsert-item-and-sync db task)]
      (update-card db task-id #(assoc-in % [:data :task-ref] (task-ref db task))))
    db))

(flow/reg-event ::toggle-following toggle-following)

(defn assign [db task-id user-id]
  (if-let [task (items/get-item db task-id)]
    (let [task (assoc-in task [:data :assigned-to] user-id)
          db (items/upsert-item-and-sync db task)]
      (update-card db task-id #(assoc-in % [:data :task-ref] (task-ref db task))))
    db))

(flow/reg-event ::assign assign)

(defn start-thread
  "A first comment on the task. Original: a comment attached to the task item."
  [db vk task-id text]
  (comment-state/comment-on db vk task-id text))

(flow/reg-event ::start-thread start-thread)

;; ---------------------------------------------------------------------------
;; The description, the tags and the archive state of a task.

(defn- refresh-card [db task-id task]
  (update-card db task-id #(assoc-in % [:data :task-ref] (task-ref db task))))

(flow/reg-event ::refresh-card
                ;; The card shows what its task item is now (its tags, checklist, deleted
                ;; and archived state), as after the task changed somewhere else.
                (fn [db task-id]
                  (if-let [task (items/get-item db task-id)] (refresh-card db task-id task) db)))

(defn set-description-blocks
  "Saves the description (the blocks [[id block] …] of the page's editor) and
  what the card shows of it: that it has one and its checklist's progress."
  [db task-id blocks]
  (if-let [task (items/get-item db task-id)]
    (let [description (into {} blocks)]
      (if (= description (get-in task [:data :description] {}))
        db
        (let [task (assoc-in task [:data :description] description)
              db (items/upsert-item-and-sync db task)]
          (refresh-card db task-id task))))
    db))

(flow/reg-event ::set-description-blocks set-description-blocks)

(defn- tag-named [db container-id label]
  (let [wanted (str/lower-case label)]
    (some #(when (and (= :tag (:item-type %)) (not (:deleted %)) (= wanted (str/lower-case (str (get-in % [:data :label])))))
             %)
          (vals (items/children db container-id)))))

(defn add-tag
  "Gives the task the tag called `label`, made first if the board has none by
  that name. Tags are items of the task container; a task keeps their ids."
  [db task-id label]
  (let [label (str/trim (str label))
        task (items/get-item db task-id)]
    (if (or (str/blank? label) (nil? task))
      db
      (let [container-id (:parent-id task)
            tag (or (tag-named db container-id label)
                    {:item-id (random-uuid) :parent-id container-id :item-type :tag :created (transit/now)
                     :access :readwrite :data {:label label}})
            id (:item-id tag)]
        (if (some #{id} (get-in task [:data :tag-ids]))
          db
          (let [db (items/upsert-item-and-sync db tag)
                task (update-in task [:data :tag-ids] (fnil conj []) id)
                db (items/upsert-item-and-sync db task)]
            (refresh-card db task-id task)))))))

(flow/reg-event ::add-tag add-tag)

(defn remove-tag
  "Takes the tag off the task."
  [db task-id tag-id]
  (if-let [task (items/get-item db task-id)]
    (let [task (update-in task [:data :tag-ids] #(vec (remove #{tag-id} %)))
          db (items/upsert-item-and-sync db task)]
      (refresh-card db task-id task))
    db))

(flow/reg-event ::remove-tag remove-tag)

(defn set-archived
  "Archives the task or brings it back; its card shows the stamp."
  [db task-id archived?]
  (if-let [task (items/get-item db task-id)]
    (let [task (assoc-in task [:data :archived?] (boolean archived?))
          db (items/upsert-item-and-sync db task)]
      (refresh-card db task-id task))
    db))

(flow/reg-event ::set-archived set-archived)

(defn open-page
  "Opens the page of task item `task-id`."
  [db task-id]
  (if-let [route (url/labeled-route (items/get-item db task-id) {})]
    (router/go db route)
    db))

(flow/reg-event ::open-page open-page)

(flow/reg-event ::visit-task-object
                ;; Expand task (ctrl-enter on a card). Original: z6/uWm opens the task
                ;; only when its task-ref is deleted?, so for a live card the key
                ;; does nothing (checked in the reference: its only events are
                ;; visit-task-object and the zoom mode ctrl itself sets).
                (fn [db vk object-id]
                  (let [object (get-in db [:items (:file-id vk) :woc :items object-id])
                        ref (get-in object [:data :task-ref])]
                    (if (and (:deleted? ref) (:item-id ref)) (open-page db (:item-id ref)) db))))

(defn delete-task
  "Deletes the task item, which its page then says (with Restore). The card
  keeps what it showed of it, as in the original run offline (its ref is
  updated when the task item is updated through update-item)."
  [db task-id]
  (if-let [task (items/get-item db task-id)]
    (items/upsert-item-and-sync db (assoc task :deleted (transit/now)))
    db))

(defn restore-task
  "Brings the deleted task item back, and its card shows it again."
  [db task-id]
  (if-let [task (items/get-item db task-id)]
    (let [task (dissoc task :deleted)
          db (items/upsert-item-and-sync db task)]
      (update-card db task-id #(assoc-in % [:data :task-ref] (task-ref db task))))
    db))

(flow/reg-event ::restore-task restore-task)
(flow/reg-event ::delete-task delete-task)

(defmethod events/on-double-click :task [vk object ^js e]
  (if-let [id (get-in object [:data :task-ref :item-id])]
    (do (flow/dispatch ::open-page id) (.stopPropagation e) (.preventDefault e))
    ((get-method events/on-double-click :default) vk object e)))

;; A task item changed through items.state.ops/update-item (as the task page
;; does) shows on its card: its color.
(hooks/add-hook :items.state.ops/did-update-item ::card-follows-item
                (fn [db task before]
                  (if (= :task (:item-type task))
                    (let [color (get-in task [:data :card-color])
                          db (if (and color (not= color (get-in before [:data :card-color])))
                               (update-card db (:item-id task) #(assoc-in % [:data :style :color] color))
                               db)]
                      ;; (A task deleted or restored, archived or tagged elsewhere shows so on its card.)
                      (if (not= (boolean (:deleted task)) (boolean (:deleted before)))
                        (refresh-card db (:item-id task) task)
                        db))
                    db)))

(defn set-following
  "Follows or unfollows the task's comments. Original: the bell."
  [db task-id user-id follow?]
  (if-let [task (items/get-item db task-id)]
    (let [fs (set (get-in task [:data :follower-ids]))]
      (if (= follow? (contains? fs user-id))
        db
        (toggle-following db task-id user-id)))
    db))

(flow/reg-event ::set-following set-following)
