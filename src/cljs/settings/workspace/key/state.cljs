(ns settings.workspace.key.state
  "The workspace's URL key (its address, /w/{key}): edited in a form that
  checks the key as it is typed (workspace.validate-new-key, debounced) and
  saved with workspace.update. Original: settings.workspace.key.state
  (W$i … iaj, main.js:376530-376590)."
  (:require [app.api :as api]
            [uni.flow :as flow]
            [workspace.state.get]))

(def ^:private form-path [::form])

(flow/reg-sub ::form (fn [db] (get-in db form-path)))
(flow/reg-sub ::state :state [::form])
(flow/reg-sub ::editing? (comp boolean :editing?) [::form])
(flow/reg-sub ::workspace-key-value :workspace-key [::form])
(flow/reg-sub ::key-updated? ::key-updated?)

(defn- workspace-id [db] (flow/sub db :workspace.state.get/active-workspace-id))

(flow/reg-event ::show-ws-key-form
                ;; Original: W$i.
                (fn [db]
                  (-> (assoc db ::key-updated? false)
                      (assoc-in form-path {:editing? true :state nil
                                           :workspace-key (:workspace-key (flow/sub db :workspace.state.get/active-workspace))}))))

(flow/reg-event ::hide-ws-key-form (fn [db] (assoc-in db form-path nil)))

(flow/reg-event ::validate-ws-key-success
                ;; Original: Y$i (only for the key still in the form).
                (fn [db key {:keys [body]}]
                  (if (= key (get-in db (conj form-path :workspace-key)))
                    (assoc-in db (conj form-path :state) (keyword (:state body)))
                    db)))

(flow/reg-event ::validate-ws-key-error (fn [db _] (assoc-in db (conj form-path :state) :error)))

(flow/reg-event ::validate-key
                ;; Original: aaj.
                (fn [db key]
                  (if (= key (get-in db (conj form-path :workspace-key)))
                    (api/request db {:action "workspace.validate-new-key" :params {:workspace-id (workspace-id db) :workspace-key key}}
                                 #(flow/dispatch ::validate-ws-key-success key %)
                                 #(flow/dispatch ::validate-ws-key-error %))
                    db)))

(flow/reg-event ::set-ws-key
                ;; Typing: checks the key once typing pauses. Original: baj (500 ms).
                (fn [db key]
                  (js/setTimeout #(flow/dispatch ::validate-key key) 500)
                  (update-in db form-path assoc :workspace-key key :state :validating :error nil)))

(flow/reg-event ::update-ws-key-success
                ;; Original: caj.
                (fn [db {:keys [body]}]
                  (-> db
                      (update-in [:user :workspaces]
                                 (fn [wss] (mapv #(cond-> % (= (workspace-id db) (:workspace-id %)) (assoc :workspace-key (:workspace-key body))) wss)))
                      (assoc-in form-path nil)
                      (assoc ::key-updated? true))))

(flow/reg-event ::update-ws-key-error
                ;; Original: daj.
                (fn [db {:keys [body]}]
                  (update-in db form-path assoc :submitting? false :error (or (:message body) "Failed to update workspace URL"))))

(flow/reg-event ::update-ws-key
                ;; Original: eaj.
                (fn [db]
                  (-> (assoc-in db (conj form-path :submitting?) true)
                      (api/request {:action "workspace.update"
                                    :params {:workspace-id (workspace-id db) :workspace-key (get-in db (conj form-path :workspace-key))}}
                                   #(flow/dispatch ::update-ws-key-success %)
                                   #(flow/dispatch ::update-ws-key-error %)))))
