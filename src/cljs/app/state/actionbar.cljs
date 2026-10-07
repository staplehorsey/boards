(ns app.state.actionbar
  "The SSO session expiry notice: shown when a single sign-on session (one a
  workspace's SSO session timeout ends early) is about to expire or has
  expired, with Extend session / Renew session; hidden until it expires
  once dismissed. Original: app.state.actionbar (gde, hde, jde, kde, lde,
  main.js:233230-233244) with the notice Cme (237687-237760), which reads
  the expiry from a cookie; here account.get-user answers it
  (sso-session-expires, sso-renew-url)."
  (:require [account.state.user]
            [uni.flow :as flow]))

(flow/reg-event ::show-saml-session-expiry-notice
                ;; Original: gde.
                (fn [db] (assoc-in db [::root :showing?] true)))

(flow/reg-sub ::saml-session-expiry-notice-showing?
              ;; Original: hde.
              (fn [db] (boolean (get-in db [::root :showing?]))))

(flow/reg-event ::clear-saml-session-expiry-notice
                ;; Dismissed. Original: jde.
                (fn [db] (-> db (assoc-in [::root :last-dismissed] (js/Date.)) (assoc-in [::root :showing?] false))))

(flow/reg-event ::hide-saml-session-expiry-notice
                ;; Original: kde.
                (fn [db] (assoc-in db [::root :showing?] false)))

(flow/reg-sub ::saml-session-last-dismissed
              ;; Original: lde.
              (fn [db] (get-in db [::root :last-dismissed])))

(def warn-before-ms
  "How long before the session ends the notice shows."
  (* 15 60 1000))

(defn expires-at
  "When the user's SSO session ends (a Date), if a workspace's timeout ends it early."
  [user]
  (some-> (:sso-session-expires user) js/Date.))

(flow/reg-sub ::session-expires (fn [user] (expires-at user)) [:account.state.user/user])
(flow/reg-sub ::renew-url (fn [user] (:sso-renew-url user)) [:account.state.user/user])

(flow/reg-event ::check
                ;; Shows the notice once the session is about to end (or has), unless it was
                ;; dismissed and hasn't expired since.
                (fn [db now]
                  (let [expires (expires-at (:user db))
                        dismissed (get-in db [::root :last-dismissed])]
                    (cond
                      (nil? expires) db
                      (and dismissed (< (.getTime now) (.getTime expires))) db
                      (>= (.getTime now) (- (.getTime expires) warn-before-ms)) (assoc-in db [::root :showing?] true)
                      :else db))))
