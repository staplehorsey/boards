(ns board.present.sidebar.state
  "The present panel's list: renaming, skipping and deleting views, and
  dragging them into another order. Kept in the present root.
  Original: board.present.sidebar.state (main.js:347339-347413, 505062-505079)."
  (:require [board.object.state.del :as del]
            [board.object.state.upd :as upd]
            [board.present.primary.state :as primary]
            [board.present.state :as present]
            [board.undo.state :as undo]
            [board.viewport.main.state :as main]
            [items.state]
            [items.state.select :as select]
            [uni.flow :as flow]))

(flow/reg-sub ::root (fn [root] root) [::primary/root])

(defn- update-root
  "Original: oci."
  [db f & args]
  (apply update-in db [:items (select/item-id db) :woc ::primary/root] f args))

(flow/reg-sub ::views-for-sidebar identity [::present/views [::main/selected-file-viewport-key]])

(defn- update-view
  "Original: i1c."
  [db id f & args]
  (apply upd/update-object-f db id f args))

(defn delete-view
  "Original: qci."
  [db id]
  (let [object (flow/sub db :items.state/item id)]
    (-> (undo/reg-checkpoint db)
        (cond-> object (del/delete-objects [object] :cascade-delete-children? false))
        undo/reg-checkpoint)))

(flow/reg-event ::delete-view delete-view)

(flow/reg-sub ::renaming-id :renaming-id [::root])
(flow/reg-sub ::renaming-id? (fn [renaming id] (= renaming id)) [::renaming-id])

(flow/reg-event ::set-renaming-view-id (fn [db id] (update-root db assoc :renaming-id id)))
(flow/reg-event ::rename-view (fn [db id title] (update-view db id assoc-in [:data :text] title)))

(defn- set-skip
  "Original: Q7b."
  [o skip?]
  (if skip?
    (assoc-in o [:data :presentation :skip?] true)
    (update-in o [:data :presentation] dissoc :skip?)))

(flow/reg-event ::set-skip-view (fn [db id skip?] (update-view db id set-skip skip?)))

(flow/reg-sub ::drag-state :drag [::root])
(flow/reg-sub ::dragging? some? [::drag-state])
(flow/reg-event ::start-dragging (fn [db id] (update-root db assoc :drag {:dragged-id id})))
(flow/reg-sub ::dragged-id :dragged-id [::drag-state])
(flow/reg-sub ::dragged-id? (fn [dragged id] (= dragged id)) [::dragged-id])
(flow/reg-sub ::drop-target :drop-target [::drag-state])

(defn set-drop-target
  "Where the dragged view would go: before or after view `target-id` (nil
  for the list's start or end), unless that leaves it in place.
  Original: Hci."
  [db target-id before?]
  (let [views (vec (flow/sub db ::views-for-sidebar))
        ids (mapv :view-id views)
        dragged (flow/sub db ::dragged-id)
        i (cond target-id (.indexOf ids target-id) before? 0 :else (dec (count ids)))
        target (get views i)
        neighbour (get views (+ i (if before? -1 1)))]
    (update-root db assoc-in [:drag :drop-target]
                 (when-not (contains? #{(:view-id target) (:view-id neighbour)} dragged)
                   {:target-id (:view-id target)
                    :before? before?
                    :order (if before?
                             (present/order-between (:order neighbour) (:order target))
                             (present/order-between (:order target) (:order neighbour)))}))))

(flow/reg-event ::set-drop-target set-drop-target)

(flow/reg-sub ::drop-target? (fn [{:keys [target-id]} id] (= target-id id)) [::drop-target])
(flow/reg-sub ::drop-before-target? :before? [::drop-target])

(defn end-dragging
  "Original: Kci."
  [db]
  (let [dragged (flow/sub db ::dragged-id)
        order (:order (flow/sub db ::drop-target))
        db (update-root db dissoc :drag)]
    (if (and dragged order)
      (update-view db dragged assoc-in [:data :presentation :order] order)
      db)))

(flow/reg-event ::end-dragging end-dragging)
