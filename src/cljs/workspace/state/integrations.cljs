(ns workspace.state.integrations
  "Integrations enabled for a workspace. Original: Wof/Xof/Yof (main.js:242364-242376)."
  (:require [app.api :as api]
            [uni.flow :as flow]
            [workspace.state.get]))

(flow/reg-sub ::integrations (fn [db workspace-id] (get-in db [::integrations workspace-id :integrations])))

(defn store-integrations [db workspace-id integrations]
  (-> db
      (assoc-in [::integrations workspace-id :integrations] integrations)
      (assoc-in [::integrations workspace-id :loading?] false)))

(defn load-integrations [db]
  (let [workspace-id (flow/sub db :workspace.state.get/active-workspace-id)]
    (if (get-in db [::integrations workspace-id :loading?])
      db
      (-> (api/request db {:action "integrations.get-all" :params {:workspace-id workspace-id}}
                       #(flow/dispatch ::store-integrations workspace-id (get-in % [:body :integrations])) nil)
          (assoc-in [::integrations workspace-id :loading?] true)))))

(defn ensure-integrations [db]
  (if (nil? (get-in db [::integrations (flow/sub db :workspace.state.get/active-workspace-id) :integrations]))
    (load-integrations db)
    db))

(flow/reg-event ::store-integrations store-integrations)
(flow/reg-event ::load-integrations load-integrations)
(flow/reg-event ::ensure-integrations ensure-integrations)
