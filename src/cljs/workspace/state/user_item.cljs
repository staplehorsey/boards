(ns workspace.state.user-item
  "Workspace-wide user data: the user item whose id is the workspace id."
  (:require [items.state.user-items :as user-items]
            [uni.flow :as flow]
            [workspace.state.get]))

(flow/reg-sub ::workspace-user-item identity
              (fn [workspace-id] [::user-items/user-item {:parent-id workspace-id :item-id workspace-id}]))
(flow/reg-sub ::active-workspace-user-item identity
              [::workspace-user-item [:workspace.state.get/active-workspace-id]])

(defn update-workspace-user-item-data [db workspace-id f & args]
  (apply user-items/update-user-item-data db {:parent-id (or workspace-id :temp) :item-id workspace-id} f args))

(flow/reg-event ::update-workspace-user-item-data update-workspace-user-item-data)

(defn assoc-in-active-workspace-user-item-data [db path value]
  (let [workspace-id (or (flow/sub db :workspace.state.get/active-workspace-id) :temp)]
    (update-workspace-user-item-data db workspace-id assoc-in path value)))

(flow/reg-event ::assoc-in-active-workspace-user-item-data assoc-in-active-workspace-user-item-data)
