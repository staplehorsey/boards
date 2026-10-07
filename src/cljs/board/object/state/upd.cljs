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
  Callers render the object before saving it (the original's engine BMc
  re-renders by type here) and sync parents themselves (hHc). The original's
  TJ calls hHc after an update unless :skip-sync-parent? (hSc), but hands it
  the object where hHc takes a vector of ids (JA maps the board's items over
  them, so an object's entries find nothing): where the original syncs is
  where the move ends and the like call hHc with ids, as the port's callers do
  (board.object.state.move/sync-parents); the options below are not needed.
  TODO(port): the spatial index BK (queries scan the board; the hover and parent
  lookups use their own grid, board.group.state/candidate-index, and hover's
  near-enough? prefilter), broadcasting,
  skip-render and ignore-dep options."
  [db {:keys [parent-id item-id] :as object} & _]
  (let [before (get-in db (items/item-path parent-id item-id))]
    (if (#{:tb-head :tb-row :comment} (:item-type object))
      ;; A table's head and rows and the board's comments are items of the board
      ;; but not objects: they draw nothing and have no place in the stack.
      (-> db
          (items/upsert-item-and-sync object)
          (track/reg-change before object))
      (-> db
          (items/upsert-item-and-sync object)
          (transient/upsert object)
          (update-index object)
          (track/reg-change before object)
          (hooks/apply-hooks ::did-modify-object-hook object before)))))

(flow/reg-event ::update-object update-object)

(defn update-object-f
  "Saves (f object & args) for object `item-id` of any board. Original: WJ."
  [db item-id f & args]
  (if-let [object (items/get-item db item-id)]
    (update-object db (apply f object args))
    db))

(flow/reg-event ::update-object-f update-object-f)

(defn update-objects [db objects] (reduce update-object db objects))

(defn- sibling-key
  "The key of the nearest object before (`step` key-before) or after
  (key-after) the one at `key` with the same parent. Original: qOb / sEc."
  [db parent-id index step key parent]
  (loop [k (step index key)]
    (when k
      (when-let [o (get-in db [:items parent-id :woc :items (vindex/id-at index k)])]
        (if (= parent (get-in o [:data :parent-object-id])) k (recur (step index k)))))))

(defn- new-order
  "The order key that puts the object at the top or bottom of the board, or
  one step up or down among its siblings (the objects with the same parent).
  Original: AEc."
  [db {:keys [parent-id] :as object} direction]
  (let [index (or (get-in db (index-path parent-id)) (vindex/empty-index))
        key (get-in object [:data :order])
        parent (get-in object [:data :parent-object-id])
        sibling (fn [step k] (sibling-key db parent-id index step k parent))]
    (case direction
      :top (vindex/key-at-end index)
      :bottom (vindex/key-at-start index)
      ;; Just before the second sibling above, or at the top.
      :up (if-let [k (some->> key (sibling vindex/key-after) (sibling vindex/key-after))]
            (vindex/key-before-key index k)
            (vindex/key-at-end index))
      ;; Just before the sibling below, or where it is.
      :down (if-let [k (some->> key (sibling vindex/key-before))]
              (vindex/key-before-key index k)
              key))))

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
