(ns account.state.user
  (:require [app.api :as api]
            [app.transit :as transit]
            [uni.flow :as flow]))

(flow/reg-sub ::user :user)
(flow/reg-sub ::user-id :user-id [::user])

(defn user-data
  ([user] (:data user))
  ([user path] (get-in user (into [:data] path))))

(flow/reg-sub ::user-data user-data [::user])

(flow/reg-sub ::feature?
              ;; Whether the user has `feature` (the server grants them to users, such as
              ;; :show-template-sidebar); locally none are granted. Original: uKb.
              (fn [user feature] (boolean (get-in user [:features feature])))
              [::user])

(defonce ^{:doc "How many settings writes the server hasn't answered: while any is out, the
  server's own copy of the settings isn't taken back (it may be older)."}
  pending-writes (atom 0))

(defn update-user-data
  "Sets `path` in the user's data. With a server it also sends
  account.update-user-data, which merges `{:data (assoc-in {} path value)}`
  (as transit) into the user's settings there, for every browser the user
  opens; the local build keeps them in the db (persisted with the library).
  Original: QF."
  [db path value & [on-success on-failure]]
  (let [db (assoc-in db (into [:user :data] path) value)]
    (if (and (api/logged-in? db) (api/server-mode?))
      (do (swap! pending-writes inc)
          (api/request db {:action "account.update-user-data" :params {:data (transit/write (assoc-in {} path value))}}
                       (fn [reply] (swap! pending-writes dec) (when on-success (on-success reply)))
                       (fn [reply] (swap! pending-writes dec) (when on-failure (on-failure reply)))))
      db)))

(flow/reg-event ::update-user-data update-user-data)

(defn- browser-timezone
  "{:tz-region :gmt-offset} as the browser reports them (the offset in
  seconds, getTimezoneOffset() * 60)."
  []
  {:tz-region (.. (js/Intl.DateTimeFormat) resolvedOptions -timeZone)
   :gmt-offset (* 60 (.getTimezoneOffset (js/Date.)))})

(defn save-timezone
  "Tells the server the browser's time zone when it differs from the one it
  has (the daily digest goes out in the person's morning). Original: BKb."
  [db]
  (when (and (api/server-mode?) (api/logged-in? db))
    (try
      (let [stored (select-keys (:user db) [:tz-region :gmt-offset])
            current (browser-timezone)]
        (when (and (not= stored current) (number? (:gmt-offset current)))
          (.catch (api/call! "account.update-profile" current) (fn [_] nil))))
      (catch :default _ nil)))
  db)

(flow/reg-event ::save-timezone save-timezone)
