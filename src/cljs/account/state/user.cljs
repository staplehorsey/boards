(ns account.state.user
  (:require [app.api :as api]
            [uni.flow :as flow]))

(flow/reg-sub ::user :user)
(flow/reg-sub ::user-id :user-id [::user])

(defn user-data
  ([user] (:data user))
  ([user path] (get-in user (into [:data] path))))

(flow/reg-sub ::user-data user-data [::user])

(defn update-user-data
  "Sets `path` in the user's data. When logged in the original also sent
  account.update-user-data to the server; the local build keeps it in the db
  (persisted with the library)."
  [db path value & _]
  (let [db (assoc-in db (into [:user :data] path) value)]
    (when (api/logged-in? db)
      ;; TODO(port): server sync (:action "account.update-user-data") once an API exists.
      nil)
    db))

(flow/reg-event ::update-user-data update-user-data)
