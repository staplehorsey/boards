(ns items.state.user-items
  "Per-user data attached to items: navbar expansion, viewport position per
  board, and so on. Stored like items, grouped by parent:

      {:user-items {parent-id {:woc {:items {item-id user-item}}}}}

  A user item has the id of the item it annotates and :item-type :user-item.
  Workspace-wide data lives in the user item whose id is the workspace id."
  (:require [account.state.user]
            [app.api]
            [items.state]
            [items.sync.state :as sync]
            [uni.flow :as flow]
            [workspace.state.get]))

(flow/reg-sub ::user-items :user-items)

(defn user-item
  "The user item for {:parent-id :item-id}, or an empty one to fill in."
  [{:keys [user-items workspace-id]} {:keys [parent-id item-id]}]
  (when item-id
    (let [parent-id (or parent-id workspace-id :temp)]
      (or (get-in user-items [parent-id :woc :items item-id])
          {:parent-id parent-id :item-id item-id :item-type :user-item}))))

(flow/reg-sub ::user-item user-item
              {:user-items [::user-items] :workspace-id [:workspace.state.get/active-workspace-id]})

(flow/reg-sub ::file-user-item
              (fn [{:keys [file user-items workspace-id]} file-id]
                (when file
                  (user-item {:user-items user-items :workspace-id workspace-id}
                             {:parent-id (or (:parent-id file) workspace-id :temp) :item-id file-id})))
              (fn [file-id]
                {:file [:items.state/item file-id]
                 :user-items [::user-items]
                 :workspace-id [:workspace.state.get/active-workspace-id]}))

(defn upsert-user-item [db {:keys [parent-id item-id] :as item} & {:keys [is-synced?]}]
  (cond-> (assoc-in db [:user-items parent-id :woc :items item-id] item)
    (and is-synced? parent-id) (assoc-in [:user-items parent-id :sync :items item-id] item)))

(defn sync-user-items [db parent-id opts]
  (if (and (flow/sub db :app.api/logged-in?) (uuid? parent-id))
    (sync/sync-items db (assoc opts :context :user-items :parent-id parent-id))
    db))

(flow/reg-event ::sync-user-items sync-user-items)

(defn update-user-item-data
  "Applies (f data & args) to the user item's data; saves and syncs it if changed."
  [db {:keys [parent-id item-id]} f & args]
  (let [parent-id (or parent-id (flow/sub db :workspace.state.get/active-workspace-id) :temp)
        item (flow/sub db ::user-item {:parent-id parent-id :item-id item-id})
        updated (update item :data #(apply f % args))]
    (if (= (:data updated) (:data item))
      db
      (-> (upsert-user-item db updated :is-synced? false)
          (sync/mark-dirty :user-items updated)
          (flow/dispatch-next ::sync-user-items parent-id nil :quiet)))))

(flow/reg-event ::update-user-item-data update-user-item-data)

(defn assoc-in-user-item-data [db user-item path value]
  (update-user-item-data db user-item assoc-in path value))

(flow/reg-event ::assoc-in-user-item-data assoc-in-user-item-data)

(flow/reg-sub ::active-workspace-item identity
              [::user-item {:parent-id [:workspace.state.get/active-workspace-id]
                            :item-id [:workspace.state.get/active-workspace-id]}])

(flow/reg-sub ::settings-item-data :data
              [::user-item {:parent-id [:account.state.user/user-id] :item-id [:account.state.user/user-id]}])

(defn update-settings-item
  "Applies (f settings & args) to the user's settings item. Original: VR."
  [db f & args]
  (let [uid (flow/sub db :account.state.user/user-id)]
    (update-user-item-data db {:parent-id uid :item-id uid} #(apply f % args))))

(flow/reg-event ::update-settings-item update-settings-item)
