(ns items.state.tree
  "Sibling order in the item tree. A parent that indexes its children keeps a
  vindex of their :order keys at [:items parent-id :woc ::index]."
  (:require [items.model.tree :as tree]
            [items.state :as items]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defn index-path [parent-id] [:items parent-id :woc ::index])

(flow/reg-sub ::children-index
              (fn [woc _] (or (::index woc) (vindex/empty-index)))
              (fn [parent-id] [:items.state/parent-woc parent-id]))

(defn with-default-order
  "Gives `item` an order key at the end of its siblings (or the start, for
  parents that add children on top)."
  [item parent db]
  (let [index (flow/sub db ::children-index (:parent-id item))]
    (tree/with-order item (if (tree/add-child-by-default-on-top? parent)
                            (vindex/key-at-start index)
                            (vindex/key-at-end index)))))

(defn index-item
  "Updates the parent's order index for `item` (added, moved or removed)."
  ([db item] (index-item db item (items/get-item db (:parent-id item))))
  ([db item parent]
   (if (and (tree/index-children? parent)
            (or (tree/orderable-tree-item? item) (tree/moved? item)))
     (let [path (index-path (:parent-id item))
           id (:item-id item)]
       (cond
         (or (items/deleted? item) (items/removed? item)) (update-in db path vindex/dissoc-id id)
         (tree/moved? item) (update-in db path vindex/dissoc-id (get-in item [:data :item-id]))
         :else (update-in db path vindex/assoc-id id (tree/order item))))
     db)))
