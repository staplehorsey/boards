(ns account.state.mfa
  "Two-factor authentication of the account: add an authenticator (a
  secret and its QR code), verify it with a code (which turns it on and
  answers recovery codes), and remove it (after confirming who you are).
  Original: account.state.mfa (main.js:249502-249557, 464879-464892)."
  (:require [account.state.user]
            [app.api :as api]
            [app.root.state :as root]
            [uni.flow :as flow]))

(def form-path
  "The verify form (the code). Original: sHe."
  [::verify-form])

(flow/reg-sub ::mfas ::mfas)
(flow/reg-sub ::mfa (fn [mfas] (first (vals mfas))) [::mfas])
(flow/reg-sub ::mfa-id :mfa-id [::mfa])
(flow/reg-sub ::verify-form (fn [db] (get-in db form-path)))
(flow/reg-sub ::mfa-submitting? :submitting? [::verify-form])

(flow/reg-event ::set-token (fn [db token] (assoc-in db (conj form-path :mfa-token) token)))

(defn- keyed
  "The server's map of authenticators, by their :mfa-id."
  [body]
  (into {} (map (fn [[_ v]] [(:mfa-id v) v])) body))

(flow/reg-event ::list-mfas-success
                ;; Original: xHe.
                (fn [db {:keys [body]}] (assoc db ::mfas (keyed body))))

(flow/reg-event ::list-mfas
                ;; Original: yHe (only while unknown).
                (fn [db]
                  (if (::mfas db)
                    db
                    (api/request db {:action "account.list-mfas" :params {}} #(flow/dispatch ::list-mfas-success %) nil))))

(flow/reg-event ::add-mfa-success
                ;; Original: nHe.
                (fn [db {:keys [body]}]
                  (-> (assoc db ::mfas (keyed body))
                      (assoc-in form-path {})
                      (root/set-modal-view ::mfa))))

(flow/reg-event ::add-mfa
                ;; Original: oHe.
                (fn [db] (api/request db {:action "account.add-mfa" :params {}} #(flow/dispatch ::add-mfa-success %) nil)))

(flow/reg-event ::remove-mfa-success
                ;; Original: pHe.
                (fn [db] (-> (dissoc db ::mfas) (update :user assoc :totp-enabled false))))

(flow/reg-event ::remove-mfa
                ;; Original: qHe.
                (fn [db]
                  (api/request db {:action "account.remove-mfa" :params {:mfa-id (flow/sub db ::mfa-id)}}
                               #(flow/dispatch ::remove-mfa-success)
                               #(flow/dispatch ::remove-mfa-failed %))))

(flow/reg-event ::remove-mfa-failed
                (fn [db {:keys [status body]}]
                  (if (= 401 status) db (assoc db ::remove-error (:message body)))))

(flow/reg-sub ::remove-error ::remove-error)

(flow/reg-event ::dissoc-recovery-codes
                ;; Original: rHe.
                (fn [db] (update-in db [::mfas (flow/sub db ::mfa-id)] dissoc :recovery-codes)))

(flow/reg-event ::verify-mfa-result
                ;; Original: tHe.
                (fn [db id {:keys [status body]}]
                  (if (= 200 status)
                    (-> db
                        (update-in [::mfas id] assoc :verified (:verified body) :recovery-codes (:recovery-codes body))
                        (update-in [::mfas id] dissoc :qr-code)
                        (assoc-in form-path {})
                        (update :user assoc :totp-enabled true))
                    (update-in db form-path assoc :submitting? false
                               :error (or (:message body) "That code isn't right.")))))

(flow/reg-event ::verify-mfa
                ;; Original: vHe.
                (fn [db]
                  (let [id (flow/sub db ::mfa-id)]
                    (-> (update-in db form-path assoc :submitting? true :error nil)
                        (api/request {:action "account.verify-mfa"
                                      :params {:mfa-id id :mfa-token (get-in db (conj form-path :mfa-token))}}
                                     #(flow/dispatch ::verify-mfa-result id %)
                                     #(flow/dispatch ::verify-mfa-result id %))))))

(flow/reg-event ::cleanup-mfa-verify-form
                ;; Original: wHe (also drops an authenticator that was never verified).
                (fn [db]
                  (let [id (flow/sub db ::mfa-id)]
                    (-> (if (get-in db [::mfas id :verified])
                          (update-in db [::mfas id] dissoc :mfa-secret)
                          (dissoc db ::mfas))
                        (assoc-in form-path {})))))
