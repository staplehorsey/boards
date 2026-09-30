(ns items.state
  "The item store: workspaces, sections, folders, files (boards), task
  containers, and board objects are all items.

  Items are grouped by parent, mirroring the original app-db layout:

      {:items {parent-id {:woc {:items {item-id item} ...}   ; working copy
                          :sync {:lock false :dirty-item-ids #{} ...}
                          :loaded? true}}
       :item-ids {item-id {:item-id .. :item-type .. :parent-id .. :stag ..}}}

  The workspace item itself lives under the `nil` parent. `:item-ids` (the
  \"heads\") is a flat index for finding an item's parent without scanning."
  (:require [items.sync.state :as sync]
            [uni.flow :as flow]))

(defn item-path [parent-id item-id] [:items parent-id :woc :items item-id])

(defn get-item
  "The item with `item-id`, looked up through the head index."
  [db item-id]
  (when-let [{:keys [parent-id]} (get-in db [:item-ids item-id])]
    (get-in db (item-path parent-id item-id))))

(defn children
  "Items whose parent is `parent-id`, as a map of id -> item."
  [db parent-id]
  (get-in db [:items parent-id :woc :items]))

(defn all-items [db]
  (mapcat (comp vals :items :woc) (vals (:items db))))

(defn item-type [item] (:item-type item))
(defn deleted? [item] (boolean (:deleted item)))
(defn removed? [item] (some? (get-in item [:data :removed])))

(defn register-head
  "Indexes the item's identity fields under :item-ids."
  [db {:keys [item-id] :as item}]
  (assoc-in db [:item-ids item-id] (select-keys item [:item-id :item-type :parent-id :stag])))

(defn upsert-item
  "Adds or replaces `item` under its parent. With `:is-synced?` the item is
  also recorded as the last synchronized version."
  [db {:keys [parent-id item-id] :as item} & {:keys [is-synced?]}]
  (cond-> (-> (register-head db item)
              (assoc-in (item-path parent-id item-id) item))
    (and is-synced? parent-id) (assoc-in [:items parent-id :sync :items item-id] item)))

(defmulti init-items-parent-type
  "Type-specific working-copy state for a container, e.g. a board's object indexes."
  (fn [_db item] (item-type item)))

(defmethod init-items-parent-type :default [db _] db)

(defn init-items-parent
  "Prepares the container for `item`'s children: an empty working copy, an
  unlocked sync record, and the loaded flag."
  [db {:keys [item-id] :as item}]
  (-> db
      (update-in [:items item-id :woc :items] #(or % {}))
      (update-in [:items item-id :sync] #(merge {:lock false} %))
      (sync/reset-dirty :items item-id)
      (assoc-in [:items item-id :loaded?] true)
      (init-items-parent-type item)))

(defn upsert-item-and-sync
  "Upserts `item` and marks it dirty for synchronization."
  [db item]
  (-> (upsert-item db item)
      (sync/mark-dirty :items item)))

(flow/reg-sub ::item (fn [db item-id] (get-item db item-id)))
(flow/reg-sub ::children (fn [db parent-id] (children db parent-id)))
(flow/reg-event ::register-head register-head)
