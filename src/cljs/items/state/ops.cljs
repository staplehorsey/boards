(ns items.state.ops
  "Item operations. Original: items.state.ops (main.js:440452)."
  (:require [items.state :as items]
            [uni.flow :as flow]))

(defn update-item
  "Replaces item `item-id` with (f item & args), saving and syncing it."
  [db item-id f & args]
  (if-let [item (flow/sub db ::items/item item-id)]
    (if-let [updated (apply f item args)]
      (items/upsert-item-and-sync db updated)
      (do (js/console.error "Updated item is nil" (str item-id)) db))
    (do (js/console.error "Item is not found in state" (str item-id)) db)))

(flow/reg-event ::update-item update-item)
