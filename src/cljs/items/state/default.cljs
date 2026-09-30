(ns items.state.default
  "The item a workspace opens by default: the last selected file, remembered
  in localStorage under whFID-<workspace-id>."
  (:require [red.storage :as storage]
            [uni.flow :as flow]
            [workspace.state.get]))

(defn- storage-key [workspace-id] (when workspace-id (str "whFID-" workspace-id)))

(defn remember-default-item!
  "Stores `item-id` as the workspace's default item, or forgets it when nil."
  [workspace-id item-id]
  (when-let [k (storage-key workspace-id)]
    (if item-id (storage/set-item k (str item-id)) (storage/remove-item k))))

(defn clear-default-item [db]
  (remember-default-item! (flow/sub db :workspace.state.get/active-workspace-id) nil)
  (assoc db ::clear-default-item? true))

(flow/reg-event ::clear-default-item clear-default-item)
(flow/reg-sub ::clear-default-item? ::clear-default-item?)
