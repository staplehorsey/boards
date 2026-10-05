(ns items.state.ops
  "Item operations. Original: items.state.ops (main.js:440452)."
  (:require [items.model.tree :as tree]
            [items.state :as items]
            [items.state.tree :as items.tree]
            [uni.flow :as flow]))

(defn update-item
  "Replaces item `item-id` with (f item & args), saving and syncing it."
  [db item-id f & args]
  (if-let [item (flow/sub db ::items/item item-id)]
    (if-let [updated (apply f item args)]
      (-> (items/upsert-item-and-sync db updated)
          (items.tree/index-item updated))
      (do (js/console.error "Updated item is nil" (str item-id)) db))
    (do (js/console.error "Item is not found in state" (str item-id)) db)))

(flow/reg-event ::update-item update-item)

(defn upsert-item
  "Adds or replaces `item`, giving a new orderable item its place at the end
  (or start) of its siblings, keeping the parent's order index and syncing
  it. Original: wH (with v9b and the did-upsert hook fLm)."
  [db item]
  (let [parent (items/get-item db (:parent-id item))
        ;; The local host confirms new items at once, with stag 0.
        item (update item :stag #(or % 0))
        item (if (and (tree/orderable-tree-item? item) (nil? (tree/order item)) parent)
               (items.tree/with-default-order item parent db)
               item)]
    (-> (items/upsert-item-and-sync db item)
        (items.tree/index-item item parent))))
