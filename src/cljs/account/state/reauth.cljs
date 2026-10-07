(ns account.state.reauth
  "Confirming who you are before a sensitive change. When the server answers
  a request with 401 fresh-token-required, the request is kept and a modal
  asks for a two-factor code (or a recovery code), the password, or (for an
  account with neither) to sign in again; once the server accepts it
  (account.verify-token-mfa, account.login), the request is sent again.
  Original: account.state.reauth (main.js:249558-249640, 464895-464908) with
  the modal jIe (gIe, aIe, bIe)."
  (:require [account.state.user]
            [app.api :as api]
            [app.root.state :as root]
            [uni.flow :as flow]))

(def ^:private form-path [::form])

(flow/reg-sub ::form (fn [db] (get-in db form-path)))
(flow/reg-sub ::mfa-recovery? (fn [db] (get-in db [::reverify-token ::mfa-recovery?])))

(defn reauth-method
  "The way to confirm: :mfa with two-factor sign-in on, else :password, else
  :sign-in (the original's :google: sign in again). Original: OHe."
  [{:keys [totp-enabled has-password]}]
  (cond totp-enabled :mfa has-password :password :else :sign-in))

(flow/reg-sub ::reauth-method (fn [db] (reauth-method (:user db))))

(flow/reg-event ::set-value (fn [db k v] (assoc-in db (conj form-path k) v)))

(defn require-reauth
  "Keeps `request` and its callbacks and asks to confirm. Original: the
  require-reauth event."
  [db request on-success on-failure]
  (-> (assoc db ::reauth {:request request :callback on-success :error-callback on-failure})
      (assoc-in form-path {})
      (dissoc ::reverify-token)
      (root/push-modal ::reauth)))

(flow/reg-event ::require-reauth require-reauth)

(defonce ^:private _hook
  (reset! api/reauth-handler (fn [request on-success on-failure]
                               (flow/dispatch ::require-reauth request on-success on-failure))))

(flow/reg-event ::flip-mfa-recovery
                ;; Original: KHe.
                (fn [db] (-> (update-in db [::reverify-token ::mfa-recovery?] not) (assoc-in form-path {}))))

(defn- finish
  "Sends the kept request again. Original: DHe (200)."
  [db]
  (let [{:keys [request callback error-callback]} (::reauth db)]
    (-> (dissoc db ::reauth)
        (assoc-in form-path {})
        (root/pop-modal ::reauth)
        (api/request request callback error-callback))))

(flow/reg-event ::reauth-response
                ;; Original: DHe.
                (fn [db {:keys [status body]}]
                  (if (<= 200 status 299)
                    (finish db)
                    (update-in db form-path assoc :submitting? false
                               :error (or (:message body) "That didn't work. Try again.")))))

(defn- send [db action params]
  (-> (update-in db form-path assoc :submitting? true :error nil)
      (api/request {:action action :params params}
                   #(flow/dispatch ::reauth-response %)
                   #(flow/dispatch ::reauth-response %))))

(flow/reg-event ::reauth
                ;; With the password. Original: GHe.
                (fn [db]
                  (send db "account.login" {:email (get-in db [:user :email])
                                            :password (get-in db (conj form-path :password))})))

(flow/reg-event ::reverify-token
                ;; With a two-factor or recovery code. Original: MHe.
                (fn [db]
                  (send db "account.verify-token-mfa"
                        (if (get-in db [::reverify-token ::mfa-recovery?])
                          {:mfa-recovery-code (get-in db (conj form-path :mfa-recovery-code))}
                          {:mfa-token (get-in db (conj form-path :mfa-token))}))))

(flow/reg-event ::sign-in-again
                ;; An account without a password or two-factor code signs in again
                ;; (the original's continue-with-google, SHe).
                (fn [db] (api/logout!) db))

(flow/reg-event ::cancel
                ;; Original: THe (the request fails as 404 would).
                (fn [db]
                  (let [{:keys [error-callback]} (::reauth db)]
                    (when error-callback (error-callback {:status 401 :body {:message "Cancelled"}}))
                    (-> (dissoc db ::reauth) (root/pop-modal ::reauth)))))
