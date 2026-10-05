(ns items.state.ops
  "Item operations. Original: items.state.ops (main.js:440452)."
  (:require [account.state.user]
            [app.transit :as transit]
            [items.model.tree :as tree]
            [items.state :as items]
            [items.state.access]
            [items.state.select]
            [items.state.tree :as items.tree]
            [items.url]
            [red.hooks :as hooks]
            [red.router]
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

(defn with-removed
  "`item` marked as removed (in the Trash) by `user-id`, or restored.
  Original: EQa."
  [item removed? user-id]
  (if removed?
    (update item :data assoc :removed (transit/now) :removed-by user-id)
    (update item :data dissoc :removed :removed-by)))

(defn select-after-delete
  "Opens the removed item's parent. Original: F5b."
  [db item]
  (flow/dispatch-next db :red.router/go (flow/sub db :items.url/best-route (:parent-id item))))

(flow/reg-event :items.state.select/select-after-delete select-after-delete)

(defmulti did-remove-item
  "After an item is removed, by item type. By default, leaves it if it was
  open. Original: did-remove-item (hLm, wsc)."
  (fn [_db item] (:item-type item)))

(defmethod did-remove-item :default [db item]
  (if (flow/sub db :items.state.select/selected-item-id? (:item-id item))
    (select-after-delete db item)
    db))

(defn remove-item
  "Moves `item` to the Trash. Original: mY. The confirmations for team homes
  and offboarding (usc) don't apply locally."
  ([db item] (remove-item db item nil))
  ([db item _opts]
   (if (and item (flow/sub db :items.state.access/can-delete? (:item-id item)))
     (let [item (with-removed item true (flow/sub db :account.state.user/user-id))]
       (-> (upsert-item db item)
           (did-remove-item item)
           (hooks/apply-hooks ::cleanup-deleted-item-hook (:item-id item))))
     db)))

(flow/reg-event ::remove-item remove-item)
