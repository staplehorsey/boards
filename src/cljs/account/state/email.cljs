(ns account.state.email
  "The account's emails: add one (a six-digit code is mailed to it), verify
  it, make it the default, remove it; and the email each workspace uses.
  The user's :emails are [{:email :email-confirmed :default?}], each
  workspace's :email the one its notifications go to.
  Original: account.state.email (Dbe, Hbe, qce, sce, wce; main.js:242095-242330),
  account.email.verification.state (Nbe, Lbe) and workspace.state.email (Ted, Red)."
  (:require [account.state.user]
            [app.api :as api]
            [app.root.state :as root]
            [app.snackbar.state :as snackbar]
            [clojure.string :as str]
            [uni.flow :as flow]
            [workspace.state.get]))

(def add-form-path
  "The add email form. Original: ice."
  [::add-form])

(def verify-form-path
  "The verification code form. Original: Jbe."
  [::verify-form])

(flow/reg-sub ::add-form (fn [db] (get-in db add-form-path)))
(flow/reg-sub ::verify-form (fn [db] (get-in db verify-form-path)))
(flow/reg-sub ::pending (fn [db email] (get-in db [::pending email])))

(defn sorted-user-emails
  "The default email first. Original: gce (sorted-user-emails)."
  [user]
  (let [emails (or (seq (:emails user)) [{:email (:email user) :email-confirmed true :default? true}])]
    (sort-by (comp not :default?) emails)))

(flow/reg-sub ::sorted-user-emails sorted-user-emails [:account.state.user/user])

(flow/reg-sub ::verified-emails
              (fn [emails] (map :email (filter :email-confirmed emails)))
              [::sorted-user-emails])

(flow/reg-sub ::workspace-email
              ;; The email a workspace uses. Original: Ued.
              (fn [[user workspaces] workspace-id]
                (or (:email (first (filter #(= workspace-id (:workspace-id %)) workspaces))) (:email user)))
              [[:account.state.user/user] [:workspace.state.get/workspaces]])

(flow/reg-event ::set-value (fn [db path k v] (assoc-in db (conj path k) v)))

(defn- message [body fallback]
  (or (:message body) fallback))

;; ---------------------------------------------------------------------------
;; Verify

(defn open-verify
  "Opens the verification code dialog for `email`. Original: Lbe."
  [db email]
  (-> (assoc-in db verify-form-path {:email email :verify-token ""})
      (root/push-modal ::verify)))

(flow/reg-event ::open-verify open-verify)

(flow/reg-event ::close-verify
                ;; Original: Mbe.
                (fn [db] (-> (assoc-in db verify-form-path nil) (root/pop-modal ::verify))))

(flow/reg-event ::verify-email-res
                ;; Original: Ebe, Fbe and Kbe.
                (fn [db {:keys [status body]}]
                  (if (= 200 status)
                    (let [email (:email body)]
                      (-> db
                          (update-in [:user :emails] (fn [es] (mapv #(cond-> % (= email (:email %)) (assoc :email-confirmed true)) es)))
                          (assoc-in verify-form-path nil)
                          (root/pop-modal ::verify)
                          (snackbar/show-success {:title (str email " has been confirmed!")})))
                    (update-in db verify-form-path assoc :submitting? false
                               :error (message body "That code isn't right.")))))

(flow/reg-event ::verify-email
                ;; Original: Hbe and Nbe.
                (fn [db]
                  (let [token (str/trim (str (get-in db (conj verify-form-path :verify-token))))]
                    (-> (update-in db verify-form-path assoc :submitting? true :error nil)
                        (api/request {:action "account.verify-email" :params {:verify-token token}}
                                     #(flow/dispatch ::verify-email-res %)
                                     #(flow/dispatch ::verify-email-res %))))))

(flow/reg-event ::send-verification-email-res
                (fn [db {:keys [status body]}]
                  (if (= 200 status)
                    (assoc-in db (conj verify-form-path :error) nil)
                    (assoc-in db (conj verify-form-path :error) (message body "Couldn't send the code. Try again.")))))

(flow/reg-event ::send-verification-email
                ;; Sends a new code and opens the dialog. Original: Cce (with PV).
                (fn [db email]
                  (-> (cond-> db (not= email (get-in db (conj verify-form-path :email))) (open-verify email))
                      (api/request {:action "account.send-verification-email" :params {:email email}}
                                   #(flow/dispatch ::send-verification-email-res %)
                                   #(flow/dispatch ::send-verification-email-res %)))))

;; ---------------------------------------------------------------------------
;; Add

(flow/reg-event ::show-add-email-form
                ;; Original: jce.
                (fn [db] (assoc-in db add-form-path {:active? true :email ""})))

(flow/reg-event ::hide-email-form
                ;; Original: kce.
                (fn [db] (assoc-in db add-form-path nil)))

(flow/reg-event ::add-email-res
                ;; Original: Abe.
                (fn [db workspace-id {:keys [status body]}]
                  (if (= 200 status)
                    (let [email (:email body)]
                      (cond-> (-> db
                                  (update-in [:user :emails]
                                             (fn [es] (conj (vec (remove #(= email (:email %)) es))
                                                            {:email email :email-confirmed false :default? false})))
                                  (assoc-in add-form-path nil)
                                  (open-verify email))
                        workspace-id (assoc-in [::after-verify] {:workspace-id workspace-id :email email})))
                    (if (= 401 status)
                      (update-in db add-form-path assoc :submitting? false)
                      (update-in db add-form-path assoc :submitting? false :error (message body "Couldn't add that email."))))))

(flow/reg-event ::add-email
                ;; Original: mce and Dbe.
                (fn [db & [workspace-id]]
                  (let [email (str/lower-case (str/trim (str (get-in db (conj add-form-path :email)))))]
                    (-> (update-in db add-form-path assoc :submitting? true :error nil)
                        (api/request {:action "account.add-email" :params {:email email}}
                                     #(flow/dispatch ::add-email-res workspace-id %)
                                     #(flow/dispatch ::add-email-res workspace-id %))))))

;; ---------------------------------------------------------------------------
;; Make default, remove

(flow/reg-event ::email-res
                ;; Original: pce and rce.
                (fn [db action email {:keys [status body]}]
                  (let [db (update db ::pending dissoc email)]
                    (cond
                      (not= 200 status)
                      (cond-> db
                        (not= 401 status) (snackbar/show-error {:title (message body "Sorry, there's a technical issue.")}))

                      (= action :default)
                      (-> db
                          (assoc-in [:user :email] email)
                          (update-in [:user :emails]
                                     (fn [es] (mapv #(assoc % :default? (= email (:email %))
                                                            :email-confirmed (or (:email-confirmed %) (:default? %)))
                                                    es))))

                      :else
                      (let [default (get-in db [:user :email])]
                        (-> db
                            (update-in [:user :emails] (fn [es] (filterv #(not= email (:email %)) es)))
                            (update-in [:user :workspaces]
                                       (fn [ws] (mapv #(cond-> % (= email (:email %)) (assoc :email default)) ws)))))))))

(flow/reg-event ::change-primary-email
                ;; Original: qce.
                (fn [db email]
                  (-> (assoc-in db [::pending email] true)
                      (api/request {:action "account.change-primary-email" :params {:email email}}
                                   #(flow/dispatch ::email-res :default email %)
                                   #(flow/dispatch ::email-res :default email %)))))

(flow/reg-event ::remove-email
                ;; Original: sce.
                (fn [db email]
                  (-> (assoc-in db [::pending email] true)
                      (api/request {:action "account.remove-email" :params {:email email}}
                                   #(flow/dispatch ::email-res :remove email %)
                                   #(flow/dispatch ::email-res :remove email %)))))

;; ---------------------------------------------------------------------------
;; The email of a workspace

(flow/reg-event ::update-member-email-res
                ;; Original: Ted's callbacks (bsc, Sed).
                (fn [db workspace-id email {:keys [status body]}]
                  (if (= 200 status)
                    (update-in db [:user :workspaces]
                               (fn [ws] (mapv #(cond-> % (= workspace-id (:workspace-id %)) (assoc :email email)) ws)))
                    (snackbar/show-error db {:title (message body "Sorry, there's a technical issue.")}))))

(flow/reg-event ::update-member-email
                ;; Original: Ted.
                (fn [db workspace-id email]
                  (api/request db {:action "workspace.update-member-email" :params {:workspace-id workspace-id :email email}}
                               #(flow/dispatch ::update-member-email-res workspace-id email %)
                               #(flow/dispatch ::update-member-email-res workspace-id email %))))
