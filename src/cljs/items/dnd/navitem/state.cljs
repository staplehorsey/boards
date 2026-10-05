(ns items.dnd.navitem.state
  "Hover and drag state for items in the navbar and the folder pages: what is
  being dragged, where it would be dropped, and the drops themselves.
  Original: items.dnd.navitem.state (oY-Xek, main.js:246680-246890,
  463564-463598).

  The data of a drag lives in the drag state of items.dnd.state, under
  ::data:

      {:dragged-item-context ctx          ; where the drag started
       :can-drop-on-context-only? bool
       :dragged-prev-item-id id           ; the dragged item's neighbours
       :dragged-next-item-id id
       :multiselect? bool                 ; several items from a folder page
       :before-item-id / :after-item-id / :parent-item-id   ; the drop target
       :drop-context ctx}"
  (:require [folder.multiselect.state :as multiselect]
            [items.dnd.accept :as accept]
            [items.dnd.state :as dnd]
            [items.model.tree :as tree]
            [items.state :as items]
            [items.state.ops :as ops]
            [items.state.tree :as items.tree]
            [uni.flow :as flow]))

(def ^:private draggable-types
  "Original: FWm."
  #{:task :folder :section :file :multipage})

(defn- assoc-some [m & kvs]
  (reduce (fn [m [k v]] (if (some? v) (assoc m k v) m)) m (partition 2 kvs)))

;; Original: oY, as the sub drag-state (A3l). Nil when nothing draggable is
;; being dragged.
(flow/reg-sub ::drag-state
              (fn [{:keys [state ids]}]
                (not-empty (assoc-some (::data state) :dragged-item-ids ids :origin-pane-id (:origin-pane-id state))))
              {:state [::dnd/drag-state] :ids [::dnd/dragged-ids draggable-types]})

;; Original: Sfl, nTk, nam, FUl, Sbk, Ivk.
(flow/reg-sub ::accepts-drop? (comp some? :dragged-item-ids) [::drag-state])
(flow/reg-sub ::dragged-item-id? (fn [state item-id] (contains? (set (:dragged-item-ids state)) item-id)) [::drag-state])
(flow/reg-sub ::target-parent-item-id? (fn [state item-id] (and (some? item-id) (= item-id (:parent-item-id state)))) [::drag-state])
(flow/reg-sub ::target-before-item-id? (fn [state item-id] (and (some? item-id) (= item-id (:before-item-id state)))) [::drag-state])
(flow/reg-sub ::target-after-item-id? (fn [state item-id] (and (some? item-id) (= item-id (:after-item-id state)))) [::drag-state])
(flow/reg-sub ::drop-context? (fn [state context] (= context (:drop-context state))) [::drag-state])

;; The item the pointer is over, outside of a drag. Original: nRe, wVk, PVj.
(flow/reg-sub ::hover-item-id ::hover-item-id)
(flow/reg-sub ::hover-item-id? (fn [hovered item-id] (= item-id hovered)) [::hover-item-id])

(defn set-hover-item-id [db item-id] (assoc db ::hover-item-id item-id))
(flow/reg-event ::set-hover-item-id set-hover-item-id)

(defn- update-data
  "Original: OAe (kLk)."
  [db f & args]
  (apply dnd/update-data db ::data f args))

(defn- neighbour-id
  "The sibling `offset` places from `item` in its parent's order, if any.
  Original: prev-item-id (J9b), next-item-id (K9b)."
  [db item offset]
  (let [ids (vec (flow/sub db :items.state.tree/ordered-child-ids (:parent-id item)))
        i (.indexOf ids (:item-id item))]
    (when (>= i 0) (get ids (+ i offset)))))

(defn- start-drag [db item-ids pane-id data]
  (-> (dnd/start-drag db item-ids pane-id {::data data})
      (set-hover-item-id nil)))

(defn on-drag-start-item
  "Original: IAe (GCl)."
  [db item pane-id {:keys [dragged-item-context can-drop-on-context-only?]}]
  (start-drag db [(:item-id item)] pane-id
              {:dragged-prev-item-id (neighbour-id db item -1)
               :dragged-next-item-id (neighbour-id db item 1)
               :dragged-item-context dragged-item-context
               :can-drop-on-context-only? can-drop-on-context-only?}))

(flow/reg-event ::on-drag-start-item on-drag-start-item)

(defn on-drag-start-items
  "Several selected items at once. Original: JAe (xOk)."
  [db item-ids pane-id {:keys [dragged-item-context can-drop-on-context-only?]}]
  (start-drag db item-ids pane-id
              {:multiselect? true
               :dragged-item-context dragged-item-context
               :can-drop-on-context-only? can-drop-on-context-only?}))

(flow/reg-event ::on-drag-start-items on-drag-start-items)

;; ---------------------------------------------------------------------------
;; Where a drop would go

(defn on-drag-over-item
  "The pointer is over `item`, `pos` ({:x :y}, as fractions of its box) in
  it: the drop would go before it (the top of the box), after it (the
  bottom) or into it. Original: PAe (W9k)."
  [db {:keys [item pos direction context can-accept-drop-f]}]
  (let [state (flow/sub db ::drag-state)
        {:keys [dragged-item-ids dragged-item-context can-drop-on-context-only? dragged-prev-item-id dragged-next-item-id]} state
        item-id (:item-id item)
        fraction (if (= :horizontal direction) (:x pos) (:y pos))
        parent (items/get-item db (:parent-id item))
        allowed? (and (or (not can-drop-on-context-only?) (= dragged-item-context context))
                      (not (contains? (set dragged-item-ids) item-id)))
        accept? (or can-accept-drop-f accept/can-accept-drop?)
        base {:dragged-item-ids dragged-item-ids :dragged-item-context dragged-item-context :db db}
        orderable? (or (some? can-accept-drop-f) (tree/orderable-tree-item? item))
        before? (and allowed? orderable? (accept? (assoc base :pos :before :item parent)))
        after? (and allowed? orderable? (accept? (assoc base :pos :after :item parent)))
        into? (and allowed? (accept? (assoc base :pos :into :item item)))
        [before after parent-id]
        (cond
          (and before? (if into? (< fraction 0.25) (< fraction 0.5)))
          (when (not= item-id dragged-next-item-id) [item-id nil nil])
          (and after? (if into? (> fraction 0.75) (>= fraction 0.5)))
          (when (not= item-id dragged-prev-item-id) [nil item-id nil])
          into? [nil nil item-id])]
    (update-data db assoc :before-item-id before :after-item-id after :parent-item-id parent-id
                 :drop-context context)))

(flow/reg-event ::on-drag-over-item on-drag-over-item)

(defn on-drag-leave-item
  "Original: QAe (iqk)."
  [db]
  (update-data db dissoc :before-item-id :after-item-id))

(flow/reg-event ::on-drag-leave-item on-drag-leave-item)

;; ---------------------------------------------------------------------------
;; Dropping

(defn- target-parent-id
  "The parent the dragged items end up in. Original: SAe."
  [db {:keys [parent-item-id after-item-id before-item-id]}]
  (or parent-item-id (:parent-id (items/get-item db (or after-item-id before-item-id)))))

(defn- drop-item
  "Moves the dragged item `item-id` to the target. Original: RAe."
  [db item-id {:keys [parent-item-id after-item-id before-item-id]}]
  (if-let [item (items/get-item db item-id)]
    (cond
      parent-item-id (ops/move-item db item parent-item-id)
      (or after-item-id before-item-id)
      (let [target-parent (:parent-id (items/get-item db (or after-item-id before-item-id)))]
        (ops/move-item db item target-parent {:after-item-id after-item-id :before-item-id before-item-id}))
      :else db)
    db))

(defn drop-items
  "Moves the dragged items to the target, one after the other: the first one
  goes after the target (or in it), the next after that one, and so on;
  before the target, they go from the last. Original: TAe (gNj)."
  [db {:keys [dragged-item-ids] :as state}]
  (loop [db db ids (vec dragged-item-ids) state state]
    (let [before? (some? (:before-item-id state))]
      (if-let [id (if before? (peek ids) (first ids))]
        (recur (drop-item db id state)
               (if before? (pop ids) (subvec ids 1))
               (cond-> state
                 (:after-item-id state) (assoc :after-item-id id)
                 (:before-item-id state) (assoc :before-item-id id)))
        db))))

(flow/reg-event ::drop-items drop-items)

(defn check-to-clear-multiselection
  "Dropping several selected items somewhere else deselects them. Original:
  UAe (D_k)."
  [db {:keys [multiselect? dragged-item-ids origin-pane-id] :as state} parent-id]
  (if (and multiselect?
           (not= (:parent-id (items/get-item db (first dragged-item-ids)))
                 (or parent-id (target-parent-id db state))))
    (multiselect/clear-selection db origin-pane-id)
    db))

(flow/reg-event ::check-to-clear-multiselection check-to-clear-multiselection)

(defn on-drop-default
  "Original: VAe (P4j)."
  [db]
  (let [state (flow/sub db ::drag-state)]
    (-> (check-to-clear-multiselection db state nil)
        (drop-items state))))

(flow/reg-event ::on-drop-default on-drop-default)

(defn on-folder-drop
  "Items dropped on the folder page itself move into that folder. Original:
  WAe (Xek)."
  [db folder state]
  (let [folder-id (:item-id folder)]
    (reduce (fn [db id]
              (if (= id folder-id)
                db
                (ops/move-item db (items/get-item db id) folder-id)))
            (check-to-clear-multiselection db state folder-id)
            (:dragged-item-ids state))))

(flow/reg-event ::on-folder-drop on-folder-drop)
