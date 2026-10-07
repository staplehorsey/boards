(ns account.state.user
  (:require [app.api :as api]
            [app.transit :as transit]
            [clojure.string :as str]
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

;; ---------------------------------------------------------------------------
;; Account settings: the name and password forms, creating a password and
;; deleting the account. Original: the account.state.user events yKb (update-name),
;; IKb (update-password), JKb (create-password) and eLb (delete-account).

(def name-form-path "Original: WA." [::name-form])
(def password-form-path "Original: CKb." [::password-form])

(flow/reg-sub ::name-form (fn [db] (get-in db name-form-path)))
(flow/reg-sub ::password-form (fn [db] (get-in db password-form-path)))
(flow/reg-sub ::has-password? (fn [user] (boolean (:has-password user))) [::user])

(flow/reg-event ::set-form-value (fn [db path k v] (assoc-in db (conj path k) v)))

(defn- split-name [name]
  (let [n (str/trim (or name ""))
        [first-name last-name] (str/split n #"\s+" 2)]
    {:first-name (or first-name "") :last-name (or last-name "")}))

(flow/reg-event ::show-name-form
                (fn [db] (assoc-in db name-form-path (assoc (split-name (get-in db [:user :name])) :active? true))))
(flow/reg-event ::hide-name-form (fn [db] (assoc-in db name-form-path nil)))

(flow/reg-event ::update-name-success
                (fn [db name] (-> (assoc-in db [:user :name] name) (assoc-in name-form-path nil))))

(flow/reg-event ::form-failed
                (fn [db path {:keys [body]}]
                  (update-in db path assoc :submitting? false :error (or (:message body) "Something went wrong."))))

(flow/reg-event ::update-name
                (fn [db]
                  (let [{:keys [first-name last-name]} (get-in db name-form-path)
                        name (str/trim (str (str/trim (or first-name "")) " " (str/trim (or last-name ""))))]
                    (-> (update-in db name-form-path assoc :submitting? true :error nil)
                        (api/request {:action "account.update-profile" :params {:first-name first-name :last-name last-name}}
                                     #(flow/dispatch ::update-name-success name)
                                     #(flow/dispatch ::form-failed name-form-path %))))))

(flow/reg-event ::show-password-form (fn [db] (assoc-in db password-form-path {:active? true})))
(flow/reg-event ::hide-password-form (fn [db] (assoc-in db password-form-path nil)))

(flow/reg-event ::update-password-res
                (fn [db {:keys [status body]}]
                  (if (= 200 status)
                    (assoc-in db password-form-path {:done? true})
                    (update-in db password-form-path assoc :submitting? false
                               :error (or (:message body) "Couldn't change the password.")))))

(flow/reg-event ::update-password
                (fn [db]
                  (let [{:keys [old-password new-password]} (get-in db password-form-path)]
                    (-> (update-in db password-form-path assoc :submitting? true :error nil)
                        (api/request {:action "account.update-password"
                                      :params {:old-password old-password :new-password new-password}}
                                     #(flow/dispatch ::update-password-res %)
                                     #(flow/dispatch ::update-password-res %))))))

(flow/reg-sub ::create-password ::create-password)

(flow/reg-event ::create-password
                ;; Emails a link to choose a password (or, without email, answers it).
                (fn [db]
                  (-> (assoc db ::create-password {:sending? true})
                      (api/request {:action "account.send-create-password" :params {}}
                                   #(flow/dispatch ::create-password-res %)
                                   #(flow/dispatch ::create-password-res %)))))

(flow/reg-event ::create-password-res
                (fn [db {:keys [status body]}]
                  (assoc db ::create-password (if (= 200 status) body {:error (or (:message body) "Couldn't send the link.")}))))

(flow/reg-sub ::delete-error ::delete-error)

(flow/reg-event ::delete-account
                (fn [db]
                  (-> (dissoc db ::delete-error)
                      (api/request {:action "account.delete" :params {}}
                                   (fn [_] (js/location.assign "/"))
                                   #(flow/dispatch ::delete-failed %)))))

(flow/reg-event ::delete-failed
                (fn [db {:keys [status body]}]
                  (if (= 401 status) db (assoc db ::delete-error (or (:message body) "Couldn't delete the account.")))))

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
  (when (and (api/server-mode?) (api/logged-in? db) (not (get-in db [:user :visitor?])))
    (try
      (let [stored (select-keys (:user db) [:tz-region :gmt-offset])
            current (browser-timezone)]
        (when (and (not= stored current) (number? (:gmt-offset current)))
          (.catch (api/call! "account.update-profile" current) (fn [_] nil))))
      (catch :default _ nil)))
  db)

(flow/reg-event ::save-timezone save-timezone)
