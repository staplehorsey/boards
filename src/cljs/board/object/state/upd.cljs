(ns board.object.state.upd
  "Saving board objects: every added, changed or deleted object goes through
  update-object, which stores and syncs the item, updates the render copy and
  the z-order index, journals the change for undo, and runs the
  did-modify-object hook. Original: board.object.state.upd (TJ, WJ, VJ;
  main.js:212380-212400, 444700-444840)."
  (:require [board.object.state.transient :as transient]
            [board.undo.track.state :as track]
            [items.state :as items]
            [red.hooks :as hooks]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defn- index-path [board-id] [:items board-id :woc :object-index])

(defn- update-index
  "Keeps the z-order index in step with the object's :order."
  [db {:keys [parent-id item-id deleted] :as object}]
  (update-in db (index-path parent-id)
             (fn [index]
               (let [index (or index (vindex/empty-index))
                     index (if (vindex/key-of index item-id) (vindex/dissoc-id index item-id) index)
                     order (get-in object [:data :order])]
                 (if (and (not deleted) (vector? order) (nil? (vindex/id-at index order)))
                   (vindex/assoc-id index item-id order)
                   index)))))

(defn update-object
  "Saves `object`. Original: TJ.
  TODO(port): per-type re-render (the render engine, BMc), the spatial index,
  syncing the parent (sync-parent, hHc), broadcasting, skip-render and
  ignore-dep options."
  [db {:keys [parent-id item-id] :as object} & _]
  (let [before (get-in db (items/item-path parent-id item-id))]
    (-> db
        (items/upsert-item-and-sync object)
        (transient/upsert object)
        (update-index object)
        (track/reg-change before object)
        (hooks/apply-hooks ::did-modify-object-hook object before))))

(flow/reg-event ::update-object update-object)

(defn update-object-f
  "Saves (f object & args) for object `item-id` of any board. Original: WJ."
  [db item-id f & args]
  (if-let [object (items/get-item db item-id)]
    (update-object db (apply f object args))
    db))

(flow/reg-event ::update-object-f update-object-f)

(defn update-objects [db objects] (reduce update-object db objects))

(defn- new-order
  "The order key that puts the object at the top, bottom, or one step up or
  down among the board's objects. Original: AEc.
  TODO(port): the original orders among siblings of the same parent and
  steps past overlapping objects only."
  [db {:keys [parent-id item-id] :as object} direction]
  (let [index (get-in db (index-path parent-id))
        key (get-in object [:data :order])]
    (case direction
      :top (if (= item-id (vindex/id-at index (vindex/last-key index))) key (vindex/key-at-end index))
      :bottom (if (= item-id (vindex/id-at index (vindex/first-key index))) key (vindex/key-at-start index))
      :up (if-let [next (vindex/key-after index key)] (vindex/key-after-key index next) key)
      :down (if-let [prev (vindex/key-before index key)] (vindex/key-before-key index prev) key))))

(defn reorder-object
  "Original: rHc/qHc."
  [db item-id direction]
  (let [object (items/get-item db item-id)]
    (if (or (nil? object) (:deleted object))
      db
      (let [order (new-order db object direction)]
        (if (= order (get-in object [:data :order]))
          db
          (update-object db (assoc-in object [:data :order] order)))))))

(flow/reg-event ::reorder-object reorder-object)
