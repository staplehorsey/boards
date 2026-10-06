(ns board.plan.stack.state
  "The stack tool of the card mode, and the stacks it adds. Original:
  main.js:474069 and :board.plan.stack.state/select-stack-tool, with the plus
  button's add-button-clicked (Myf, Lyf, Kyf) and the cards' grid (F1).
  A stack is a board object of type :stack; its cards are card objects with
  the stack as their :parent-object-id, in the order of their task items; in
  the notes mode (where there are no tasks) they are notes, in the order of
  their :stack-order. The stack panel lists them too (board.plan.stack.views).
  A card being dragged shows where it would land (Ayf with xyf and vyf): the
  stack under the pointer keeps a slot for it, drawn as a placeholder, and the
  stack it left closes up. A stack resizes to whole rows (l7b); the plus and
  \"N more\" buttons are drawn by board.plan.stack.canvas."
  (:require [account.state.user]
            [board.voting.state]
            [board.comment.state :as comment-state]
            [board.editor.views :as editor-views]
            [board.input.state :as input]
            [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.object.render :as render]
            [board.object.state.move :as move]
            [board.object.state.moving :as moving]
            [board.object.state.transient :as transient]
            [board.object.state.add :as object-add]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.resize.state :as resize]
            [red.hooks :as hooks]
            [board.plan.stack.object :as object]
            [board.plan.note.object :as note-object]
            [board.plan.task.object :as task-object]
            [board.plan.task.state :as task]
            [board.selection.state :as selection]
            [board.tool.state :as tool]
            [board.tool.views :as tool-views]
            [board.text.state :as text]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [items.state :as items]
            [task.features]
            [theme.state]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :stack [k]
  {:key k :type :stack :icon :obj-stack-20 :tooltip "Add stack" :shortcut ["S"] :cursor add/crosshair-cursor
   :no-object-select? true})

(flow/reg-event ::select-stack-tool (fn [db & {:as opts}] (add/select-placement-tool db :stack opts)))

(defmethod add/new-object-data :stack [_ _]
  {:object-type :stack
   :size object/default-size
   :content (add/template-block :stack)
   :hitboxes nil
   :ref-item-deps nil
   :v 91
   :rect {:width (object/initial-width) :height (object/initial-height)}})

;; A stack is placed with a click and opens for its title.
(defmethod add-views/edit-on-add? :stack [_] true)

(defmethod tool-views/tool-mouse-move :stack [db _ vk info] (add-views/update-placeholder-pos db vk info))
(defmethod tool-views/tool-mouse-leave :stack [db _ _ _] (add-views/preadd-leave-canvas db))
(defmethod tool-views/tool-mouse-down :stack [_ vk e] (add-views/start-placement! vk e))

;; A stack's text size is its size, which is the size of its cards.
(defmethod text/supported-text-sizes :stack [_] [:xs :s :m :l0])

(defmethod text/set-font-size :stack [o size] (assoc-in o [:data :size] size))

(defmethod editor-views/theme-variant :stack [_ _] "default")

;; The title is centered and bold between the room the buttons take.
(defmethod editor-views/editor-rect :stack [object] (object/title-box object))

(defmethod editor-views/text-style :stack [_]
  {:font-size object/title-font-size :align :center :bold? true :line-height object/title-height
   :theme-name "stack-overrides" :padding {:top 0 :right 0 :bottom 0 :left 0}})

(defmethod editor-views/placeholder-text :stack [_] "Add title")

(defn- card-order
  "Where a card is among its stack's: its task item's order, a note's own.
  Original: qyf sorts the notes by the order of the objects."
  [db o]
  (if (= :note (get-in o [:data :object-type]))
    (or (get-in o [:data :stack-order]) 0)
    (let [t (some->> (get-in o [:data :task-ref :item-id]) (items/get-item db))]
      (or (first (get-in t [:data :order])) 0))))

(defn cards
  "The card objects (tasks or notes) in stack `stack-id` of board `board-id`,
  in order. Original: qyf."
  [db board-id stack-id]
  (->> (vals (items/children db board-id))
       (filter #(and (not (:deleted %)) (= stack-id (get-in % [:data :parent-object-id]))
                     (contains? #{:task :note} (get-in % [:data :object-type]))))
       (sort-by #(card-order db %))))

(defn layout-cards
  "Puts the cards of stack `stack-id` in its grid, one slot each in order.
  Original: F1. The cards past its slots are hidden; the stack counts them
  (:more-count) for its \"N more\" button."
  [db board-id stack-id]
  (let [stack (get-in db (items/item-path board-id stack-id))
        ctx (placeholder/render-context db board-id)
        n (count (cards db board-id stack-id))
        more (max 0 (- n (:capacity (object/grid stack))))
        db (if (not= more (get-in stack [:data :more-count] 0))
             (upd/update-object db (update stack :data (fn [d] (if (pos? more) (assoc d :more-count more) (dissoc d :more-count)))))
             db)]
    (reduce (fn [db [i card]]
              (let [r (object/card-rect stack i)
                    card (-> card
                             (assoc-in [:data :rect] (or r (merge (get-in card [:data :rect]) (select-keys (object/card-rect stack 0) [:x :y]))))
                             (assoc-in [:data :stack-size] (object/stack-size stack)))
                    card (if r (update card :data dissoc :overflow?) (assoc-in card [:data :overflow?] true))]
                (upd/update-object db (render/render-object card ctx))))
            db (map-indexed vector (cards db board-id stack-id)))))

(defn- empty-title? [db card]
  (if (= :note (get-in card [:data :object-type]))
    (note-object/empty-note? card)
    (let [t (some->> (get-in card [:data :task-ref :item-id]) (items/get-item db))]
      (empty? (get-in t [:data :title])))))

(defn- new-card
  "A new card for stack `stack`: a note when the board has no tasks (the
  notes mode), else a task card. Original: Lyf's choice."
  [db board-id stack top-order]
  (let [size (object/stack-size stack)
        notes? (and (not (flow/sub db :task.features/tasks-in-boards? board-id))
                    (flow/sub db :task.features/notes-in-boards?))
        card (-> (add/new-object db {:type (if notes? :note :task)} board-id)
                 (update :data assoc :group-type :stack :stack-size size :parent-object-id (:item-id stack))
                 (assoc-in [:data :style :color] (get-in stack [:data :style :color] :blue))
                 (assoc-in [:data :rect] (object/card-rect stack 0)))]
    (cond-> card
      notes? (assoc-in [:data :stack-order] (dec top-order)))))

(defn add-card
  "Adds a card at the top of the stack, selects it and opens it for its
  title; not while the card already there is still empty and being edited.
  Original: Myf with Lyf."
  [db vk stack-id]
  (let [board-id (:file-id vk)
        stack (get-in db (items/item-path board-id stack-id))
        top (first (cards db board-id stack-id))]
    (if (or (nil? stack)
            (and top (empty-title? db top) (flow/sub db ::input/is-input-object-id? (:item-id top) vk)))
      db
      (let [card (new-card db board-id stack (if top (card-order db top) 0))
            id (:item-id card)
            note? (= :note (get-in card [:data :object-type]))
            db (cond-> (object-add/add-object db card)
                 (not note?) (task/attach-task-item board-id id :order :first)
                 true (layout-cards board-id stack-id))
            added (get-in db (items/item-path board-id id))]
        (-> (selection/select-object db vk added)
            (undo/reg-checkpoint :operation :undo/add)
            (input/set-input-object-id id vk :force? true :first-edit? true))))))

(flow/reg-event ::add-button-clicked add-card)

(flow/reg-event ::add-note-to-stack
                ;; A note at the top of the stack, opened for its title. Original: Jyf.
                (fn [db vk stack-id] (add-card db vk stack-id)))

(defn- comment-times
  "The times of the comments on card object `card-id`: its threads and their
  replies."
  [children card-id]
  (let [roots (filter #(= card-id (get-in % [:data :attached-to-id])) (comment-state/threads-in children))
        all (concat roots (mapcat #(comment-state/replies-in children (:item-id %)) roots))]
    (keep #(some-> (get-in % [:data :published]) .getTime) all)))

(declare set-orders)

(defn sort-cards
  "Puts the cards of stack `stack-id` in the order `how`: :newest, :oldest,
  :latest-comment, :most-comments or :most-votes, by giving their task items
  new orders. Original: Hyf.
  :most-votes counts the votes of the board's last ended voting session
  (board.voting.state; none without a server, which keeps the order)."
  [db vk stack-id how]
  (let [board-id (:file-id vk)
        children (items/children db board-id)
        cards (cards db board-id stack-id)
        created #(or (some-> (get-in (if (= :note (get-in % [:data :object-type]))
                                       %
                                       (items/get-item db (get-in % [:data :task-ref :item-id])))
                                     [:created])
                             .getTime)
                     0)
        sorted (case how
                 :newest (sort-by created > cards)
                 :oldest (sort-by created cards)
                 :latest-comment (sort-by #(- (or (apply max (cons 0 (comment-times children (:item-id %)))) 0)) cards)
                 :most-comments (sort-by #(- (count (comment-times children (:item-id %)))) cards)
                 :most-votes (let [session (get-in db [:board.voting.state/sessions board-id])
                                   votes (when-not (:running? session) (:votes session))]
                               (sort-by #(- (get votes (keyword (str (:item-id %))) 0)) cards))
                 cards)
        db (set-orders db (map :item-id sorted))]
    (layout-cards db board-id stack-id)))

(flow/reg-event ::sort-cards sort-cards)


;; ---------------------------------------------------------------------------
;; A card being dragged: the slot it would take

(defn- contains-point? [r {:keys [x y]}]
  (and (<= (:x r) x (+ (:x r) (:width r))) (<= (:y r) y (+ (:y r) (:height r)))))

(defn- stack-at
  "The stack whose rect holds `p`, the one on top when several do."
  [db board-id p]
  (->> (vals (items/children db board-id))
       (filter #(and (not (:deleted %)) (= :stack (get-in % [:data :object-type]))
                     (contains-point? (get-in % [:data :rect]) p)))
       (sort-by #(get-in % [:data :order]) compare)
       last))

(defn- slot-at
  "The index of the slot of `stack`'s grid at point `p`, at most `limit`
  (the cards already there). Original: vyf."
  [stack p limit]
  (let [{:keys [area cols rows card]} (object/grid stack)
        col (-> (/ (- (:x p) (:x area)) (+ (:width card) 12)) js/Math.floor (max 0) (min (dec cols)))
        row (-> (/ (- (:y p) (:y area)) (+ (:height card) 12)) js/Math.floor (max 0) (min (dec rows)))]
    (min (+ (* row cols) col) limit)))

(defn- drag-pointer
  "Where the pointer is in move `m`: the viewport's pointer, else the grab
  point moved by the delta, else the center of the dragged card (`moved?`:
  as it is saved after the move). Snapping moves the card but not the pointer."
  [db m card & {:keys [moved?]}]
  (cond
    (and (:with-pointer? m) @viewport/pointer-window-pos)
    (flow/sub db ::viewport/pointer-pos {:file-id (:file-id m)})
    (:with-pointer? m)
    {:x (+ (:x (:start-pos m)) (:x (:delta m))) :y (+ (:y (:start-pos m)) (:y (:delta m)))}
    :else
    (let [r (get-in card [:data :rect])
          d (if moved? {:x 0 :y 0} (:delta m))]
      {:x (+ (:x r) (:x d) (/ (:width r) 2)) :y (+ (:y r) (:y d) (/ (:height r) 2))})))

(defn- target-slot
  "Where card `card` dragged in move `m` would land: {:stack-id :index}, nil
  outside every stack. The index counts the stack's other cards."
  [db board-id m card]
  (let [p (drag-pointer db m card)]
    (when-let [stack (stack-at db board-id p)]
      (let [others (remove #(= (:item-id card) (:item-id %)) (cards db board-id (:item-id stack)))]
        {:stack-id (:item-id stack) :index (slot-at stack p (count others))}))))

(defn- preview-stack
  "Draws the cards of `stack-id` as they would sit while card `drag` moves:
  without it, and with a slot kept where it would land. Only the render copies
  change; the move saves the real layout."
  [db board-id stack-id {:keys [card-id slot]}]
  (let [stack (get-in db (items/item-path board-id stack-id))
        others (remove #(= card-id (:item-id %)) (cards db board-id stack-id))
        i (when (= stack-id (:stack-id slot)) (min (:index slot) (count others)))
        ordered (if i (concat (take i others) [nil] (drop i others)) others)
        ctx (placeholder/render-context db board-id)]
    (reduce (fn [db [n card]]
              (if-not card
                db
                (let [r (object/card-rect stack n)
                      card (-> card
                               (assoc-in [:data :rect] (or r (merge (get-in card [:data :rect]) (select-keys (object/card-rect stack 0) [:x :y]))))
                               (assoc-in [:data :stack-size] (object/stack-size stack)))
                      card (if r (update card :data dissoc :overflow?) (assoc-in card [:data :overflow?] true))]
                  (transient/upsert db (render/render-object card ctx)))))
            db (map-indexed vector ordered))))

(defn- restore-stack
  "Shows the cards of `stack-id` as saved."
  [db board-id stack-id]
  (reduce (fn [db card] (transient/upsert db card)) db (cards db board-id stack-id)))

(defn- drag-card
  "The move of card `card` now at `m`'s delta: shows where it would land."
  [db board-id m card]
  (let [slot (target-slot db board-id m card)
        before (::card-drag db)
        own (when (task-object/in-stack? card) (get-in card [:data :parent-object-id]))]
    (if (and (= slot (:slot before)) (= (:card-id before) (:item-id card)))
      db
      (let [drag {:card-id (:item-id card) :slot slot}
            touched (into (set (:touched before)) (keep identity [own (:stack-id slot) (get-in before [:slot :stack-id])]))
            db (assoc db ::card-drag (assoc drag :touched touched))]
        (reduce (fn [db id] (preview-stack db board-id id drag)) db touched)))))

(defmethod moving/on-movement-updated :task [m card db]
  ;; Only the cards dragged themselves, not those a moved stack carries.
  (let [own (when (task-object/in-stack? card) (get-in card [:data :parent-object-id]))]
    [m (if (and (contains? (:direct-ids m) (:item-id card)) (not (contains? (:direct-ids m) own)))
         (drag-card db (:file-id m) m card)
         db)]))

(defmethod moving/moving-object :task [card m]
  ;; A card dragged out of its stack is a loose card again (its width back to
  ;; a card's), one dragged over a stack takes the stack's size.
  (let [moved ((get-method moving/moving-object :default) card m)
        db @flow/app-db
        {:keys [card-id slot]} (::card-drag db)
        file-id (:file-id m)
        stack (some->> (:stack-id slot) (items/item-path file-id) (get-in db))
        ctx {:theme (flow/sub db :theme.state/theme file-id)}]
    (cond
      (not= card-id (:item-id card)) moved
      (and (task-object/in-stack? card) (nil? stack))
      (render/render-object (-> moved (update :data dissoc :parent-object-id :stack-size) (assoc-in [:data :group-type] nil)) ctx)
      (and stack (not (task-object/in-stack? card)))
      (render/render-object (-> moved
                                (update :data assoc :group-type :stack :stack-size (object/stack-size stack) :parent-object-id (:item-id stack))
                                (assoc-in [:data :rect :width] (:width (object/card-sizes (object/stack-size stack)))))
                            ctx)
      :else moved)))

(defn- end-card-drag
  "Ends the preview: the stacks it touched show as saved."
  [db board-id]
  (if-let [{:keys [touched]} (::card-drag db)]
    (reduce (fn [db id] (restore-stack db board-id id)) (dissoc db ::card-drag) touched)
    db))

(hooks/add-hook :board.object.state.move/did-rollback-hook ::end-card-drag
                (fn [db {:keys [file-id]}] (end-card-drag db file-id)))

(flow/reg-sub ::hover-slot
              ;; The slot a dragged card would take in stack `stack-id`, for its placeholder.
              (fn [db _vk stack-id]
                (let [{:keys [slot]} (::card-drag db)]
                  (when (and (flow/sub db ::moving/moving-objects?) (= stack-id (:stack-id slot)))
                    (:index slot)))))

;; ---------------------------------------------------------------------------
;; Moving cards: out of a stack, into one, or to another slot of the same one

(defn- set-orders
  "Gives the cards `ids` (in order) the orders 0, 1, … (their task items'; a
  note's own)."
  [db ids]
  (reduce (fn [db [i id]]
            (let [card (items/get-item db id)]
              (if (= :note (get-in card [:data :object-type]))
                (upd/update-object db (assoc-in card [:data :stack-order] i))
                (if-let [task (items/get-item db (get-in card [:data :task-ref :item-id]))]
                  (items/upsert-item-and-sync db (assoc-in task [:data :order] [i]))
                  db))))
          db (map-indexed vector ids)))

(defn- place-in-stack
  "Puts card `card-id` in `stack` at slot `idx` among the stack's other cards."
  [db board-id card-id stack idx]
  (let [others (map :item-id (remove #(= card-id (:item-id %)) (cards db board-id (:item-id stack))))
        idx (min idx (count others))
        ids (concat (take idx others) [card-id] (drop idx others))
        card (get-in db (items/item-path board-id card-id))
        card (-> card
                 (update :data assoc :group-type :stack :stack-size (object/stack-size stack)
                         :parent-object-id (:item-id stack)))
        db (upd/update-object db (render/render-object card (placeholder/render-context db board-id)))]
    (-> (set-orders db ids)
        (layout-cards board-id (:item-id stack)))))

(defn- leave-stack
  "Makes card `card-id` an ordinary card where it was dropped."
  [db board-id card-id]
  (let [card (get-in db (items/item-path board-id card-id))
        stack-id (get-in card [:data :parent-object-id])
        card (-> card
                 (update :data dissoc :parent-object-id :stack-size)
                 (assoc-in [:data :group-type] nil))
        db (upd/update-object db (render/render-object card (placeholder/render-context db board-id)))]
    (layout-cards db board-id stack-id)))

(defn- did-move-card [db card {:keys [file-id direct-ids] :as m}]
  (let [id (:item-id card)
        old-stack-id (when (task-object/in-stack? card) (get-in card [:data :parent-object-id]))
        db (end-card-drag db file-id)
        others-in #(count (remove (fn [c] (= id (:item-id c))) (cards db file-id (:item-id %))))
        pointer (drag-pointer db m card :moved? true)
        target (stack-at db file-id pointer)]
    (cond
      ;; A stack moved with its cards leaves them be.
      (and old-stack-id (contains? (set direct-ids) old-stack-id)) db
      target (let [idx (slot-at target pointer (others-in target))]
               (if (= (:item-id target) old-stack-id)
                 (place-in-stack db file-id id target idx)
                 (let [db (place-in-stack db file-id id target idx)]
                   (if old-stack-id (layout-cards db file-id old-stack-id) db))))
      old-stack-id (leave-stack db file-id id)
      :else db)))

(defmethod move/did-move-object :task [db card opts] (did-move-card db card opts))
;; Original: QQm :note, which only lets a note leave the stack it was moved out of.
(defmethod move/did-move-object :note [db card opts] (did-move-card db card opts))

;; ---------------------------------------------------------------------------
;; Resizing a stack: it is as high as a whole number of rows of cards, and its
;; cards follow it.

(defn- min-stack-size [stack]
  (let [{:keys [width height]} (object/slot-size (object/stack-size stack))]
    {:width (+ width 12) :height (+ 60 height 48)}))

(defmethod resize/min-size :stack [stack] (min-stack-size stack))

(defmethod resize/on-resize :stack [stack]
  (let [{:keys [height]} (object/slot-size (object/stack-size stack))
        h (get-in stack [:data :rect :height])
        rows (max 1 (js/Math.round (/ (- h 60 48) height)))]
    (assoc-in stack [:data :rect :height] (+ 60 (* rows height) 48))))

(hooks/add-hook :board.object.state.upd/did-modify-object-hook ::layout-on-resize
                (fn [db object before]
                  (if (and before (= :stack (get-in object [:data :object-type])) (not (:deleted object))
                           (not= (get-in object [:data :rect]) (get-in before [:data :rect])))
                    (layout-cards db (:parent-id object) (:item-id object))
                    db)))
