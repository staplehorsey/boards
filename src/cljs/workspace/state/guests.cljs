(ns workspace.state.guests
  "The workspace's guests (people outside it with boards shared with them)
  and what is shared with each; promoting a guest to a member, and
  removing a guest (taking back what was shared). Original:
  workspace.state.guests (j4i … t4i, main.js:372141-372210, 516845-516872),
  where guests are members with a guest role; on this server they are the
  people shares reach outside the workspace (guests.list, guests.promote,
  guests.remove)."
  (:require [app.api :as api]
            [clojure.string :as str]
            [uni.flow :as flow]
            [workspace.state.get]
            [workspace.state.members]))

(flow/reg-sub ::status (fn [db] (get db ::status :not-ready)))
(flow/reg-sub ::loading? #(= :loading %) [::status])
(flow/reg-sub ::shared-items ::shared-items)
(flow/reg-sub ::notice ::notice)

(flow/reg-event ::set-status (fn [db status] (assoc db ::status status)))
(flow/reg-event ::set-shared-items (fn [db guests] (assoc db ::shared-items guests)))

(flow/reg-event ::load-shared-items-res
                (fn [db {:keys [status body]}]
                  (if (= 200 status)
                    (assoc db ::shared-items (vec body) ::status :loaded)
                    (assoc db ::shared-items nil ::status :error))))

(defn- workspace-id [db] (flow/sub db :workspace.state.get/active-workspace-id))

(flow/reg-event ::load-shared-items
                ;; Original: o4i (guests.list).
                (fn [db]
                  (-> (assoc db ::status :loading)
                      (api/request {:action "guests.list" :params {:workspace-id (workspace-id db)}}
                                   #(flow/dispatch ::load-shared-items-res %)
                                   #(flow/dispatch ::load-shared-items-res %)))))

(flow/reg-event ::promote-guest-success
                ;; Original: q4i.
                (fn [db {:keys [role]}]
                  (flow/dispatch ::load-shared-items)
                  (flow/dispatch :workspace.state.members/load-members (workspace-id db))
                  (assoc db ::notice (str "Promoted to workspace " (case role "admin" "admin" ("viewer" "commenter") role "editor")))))

(flow/reg-event ::promote-guest-error
                ;; Original: r4i.
                (fn [db reply]
                  (assoc db ::notice (or (some-> reply :body :message) "Sorry, there was an error promoting this guest"))))

(flow/reg-event ::promote-guest
                ;; Original: s4i.
                (fn [db {:keys [user-id role]}]
                  (api/request (dissoc db ::notice)
                               {:action "guests.promote" :params {:workspace-id (workspace-id db) :user-id user-id :role role}}
                               #(flow/dispatch ::promote-guest-success {:role role})
                               #(flow/dispatch ::promote-guest-error %))))

(flow/reg-event ::remove-guest
                ;; Original: t4i.
                (fn [db user-id]
                  (api/request (dissoc db ::notice)
                               {:action "guests.remove" :params {:workspace-id (workspace-id db) :user-id user-id}}
                               #(flow/dispatch ::load-shared-items)
                               #(flow/dispatch ::promote-guest-error %))))

(defn csv
  "The guests as CSV: email, name, and each shared board with its access."
  [guests]
  (let [cell #(str "\"" (str/replace (str %) "\"" "\"\"") "\"")]
    (str/join "\n" (cons (str/join "," (map cell ["Email" "Name" "Shared" "Access"]))
                         (for [{:keys [email name shared-items]} guests
                               {:keys [title role]} shared-items]
                           (str/join "," (map cell [email name title role])))))))

(flow/reg-event ::download-csv
                ;; "Download as CSV".
                (fn [db]
                  (let [url (js/URL.createObjectURL (js/Blob. #js [(csv (::shared-items db))] #js {:type "text/csv;charset=utf-8"}))
                        a (js/document.createElement "a")]
                    (set! (.-href a) url)
                    (set! (.-download a) "guests.csv")
                    (.click a)
                    (js/setTimeout #(js/URL.revokeObjectURL url) 10000))
                  db))
