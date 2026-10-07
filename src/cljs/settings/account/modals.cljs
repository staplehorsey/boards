(ns settings.account.modals
  "The account settings' dialogs: setting up two-factor authentication
  (with the recovery codes to keep), creating a password, deleting the
  account, and confirming who you are before a sensitive change.
  Original: C0i with w0i, v0i, z0i, x0i, y0i and A0i (main.js:370174-370398),
  the settings.account.views/create-password and delete-account modals
  (516582-516640) and jIe with gIe, aIe and bIe (249641-249748)."
  (:require [account.state.email]
            [account.state.mfa]
            [account.state.reauth]
            [account.state.user]
            [app.root.state]
            [app.root.views :as root-views]
            [clojure.string :as str]
            [common.button :refer [styled-button centered]]
            [common.icon]
            [reagent.core :as r]
            [settings.account.views]
            [settings.layout :as l]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

;; ---------------------------------------------------------------------------
;; Two-factor authentication

(defn- step
  "Original: x0i."
  [n text]
  [:div {:class (css :line-height "20px" :color (v :fg-subtle) :display :flex :margin-bottom "12px")}
   [:div {:class (css :display :flex :align-items :center :justify-content :center :width "20px" :height "20px"
                      :border-radius "10px" :flex-shrink 0 :margin-right "10px" :font-weight 700 :color (v :fg-base)
                      :background-color (v :bg-inset))}
    n]
   text])

(defn- lock-badge
  "Original: v0i."
  [enabled?]
  [:div {:class (cx (css :width "30px" :height "30px" :border-radius "15px")
                    (if enabled? (css :background-color (v :bg-accent-green)) (css :background-color (v :bg-accent-orange)))
                    (css :margin-bottom "18px" :display :flex :align-items :center :justify-content :center))}
   [common.icon/icon {:icon (if enabled? :lock-outline-20 :lock-unlocked-20) :color "var(--us-fg-on-color-31249f46)"}]])

(defn- manual-code
  "Original: y0i."
  [secret]
  (r/with-let [shown? (r/atom false)]
    (if @shown?
      [:div {:data-wc "mfa-secret" :class (css :font-family "Monsical,Courier,monospace" :user-select :all)} secret]
      [:a {:href "#" :class (css :color (v :fg-accent-blue) :cursor :pointer)
           :on-click (fn [^js e] (.preventDefault e) (reset! shown? true))}
       "Enter code manually"])))

(defn- verify-form
  "Original: z0i."
  [{:keys [qr-code mfa-secret]}]
  (r/with-let [secret mfa-secret]
    (let [{:keys [mfa-token submitting? error]} (<sub :account.state.mfa/verify-form)]
      [:form {:on-submit (fn [^js e] (.preventDefault e) (flow/dispatch :account.state.mfa/verify-mfa))}
       [step 1 "Scan this code using an authentication app like Authy, 1Password, or Google Authenticator."]
       [:div {:class (css :display :flex :flex-direction :column :align-items :center :margin-bottom "24px")}
        (when qr-code
          [:img {:src (str "data:image/svg+xml;base64," qr-code) :alt "QR code"
                 :class (css :width "120px" :margin-bottom "12px" :padding "6px" :border-radius "4px" :background-color "#fff")}])
        [manual-code secret]]
       [step 2 "Type the code that is displayed in that app."]
       [l/form-error error]
       [:div {:class (css :display :flex :gap "10px")}
        [l/input {:value mfa-token :auto-focus true :disabled? submitting? :input-mode "numeric" :auto-complete "one-time-code"
                  :placeholder "123456" :aria-label "Two-factor code" :max-length 6
                  :class (css :flex-grow 1) :on-change #(flow/dispatch :account.state.mfa/set-token %)}]
        [l/submit-button {:value "Verify" :size :m :disabled? (or submitting? (not (re-matches #"\d{6}" (or mfa-token ""))))
                          :class (css :width "130px")}]]])
    (finally (flow/dispatch :account.state.mfa/cleanup-mfa-verify-form))))

(defn- recovery-text [codes email]
  (str/join "\n" (concat ["Boards 2FA recovery codes" "Account email:" email "Date:" (.toLocaleDateString (js/Date.))
                          "Recovery codes:"]
                         codes)))

(defn- download! [text]
  (let [url (js/URL.createObjectURL (js/Blob. #js [text] #js {:type "text/plain;charset=utf-8"}))
        a (js/document.createElement "a")]
    (set! (.-href a) url)
    (set! (.-download a) "boards-recovery-codes.txt")
    (.click a)
    (js/setTimeout #(js/URL.revokeObjectURL url) 10000)))

(defn- print!
  "Prints the codes from a hidden frame. Original: r0i with q0i, p0i, o0i."
  [codes email]
  (let [frame (js/document.createElement "iframe")]
    (doseq [[k v] [["width" 0] ["height" 0] ["frameborder" 0]]] (.setAttribute frame k v))
    (.appendChild js/document.body frame)
    (let [doc (.-contentDocument frame)
          esc #(-> % (str/replace "&" "&amp;") (str/replace "<" "&lt;"))]
      (set! (.. doc -body -innerHTML)
            (str "<div style='font-family:system-ui,sans-serif'><h1 style='text-align:center'>Boards 2FA recovery codes</h1>"
                 "<h3>Account email:</h3><p>" (esc email) "</p><h3>Date:</h3><p>" (.toLocaleDateString (js/Date.)) "</p>"
                 "<h3>Recovery codes:</h3>" (str/join (map #(str "<div style='font-family:monospace'>" (esc %) "</div>") codes)) "</div>"))
      (js/setTimeout (fn [] (.print (.-contentWindow frame)) (js/setTimeout #(.remove frame) 1000)) 150))))

(defn- recovery-codes
  "Original: A0i with m0i (the list)."
  [{codes :recovery-codes} email]
  (r/with-let [codes codes]
    [:div {:class (css :text-align :center) :data-wc "recovery-codes"}
     [:p {:class (css :margin-bottom "20px")}
      [:strong {:class (css :display :block)} "Now, save these recovery codes to a safe place."]
      "They will let you login if you cannot access your two-factor auth app."]
     (into [:div {:class (css :display :grid :grid-template-columns "1fr 1fr" :gap "8px" :margin-bottom "20px"
                              :font-family "Monsical,Courier,monospace" :font-size "15px")}]
           (for [c codes] ^{:key c} [:div {:data-recovery-code c} c]))
     [:div {:class (css :display :grid :grid-template-columns "1fr 1fr" :gap "10px")}
      [styled-button {:variant :secondary :size :m :on-click #(download! (recovery-text codes email))} [centered "Download"]]
      [styled-button {:variant :secondary :size :m :on-click #(print! codes email)} [centered "Print"]]]]
    (finally (flow/dispatch :account.state.mfa/dissoc-recovery-codes))))

(defn- mfa-modal
  "Original: C0i with w0i."
  []
  (let [{:keys [email]} (<sub :account.state.user/user)
        mfa (<sub :account.state.mfa/mfa)
        close #(flow/dispatch :app.root.state/set-modal-view nil)]
    [l/prompt {:labelledby "mfa-header" :on-close close :class (css :max-width "500px") :data-wc "mfa-dialog"}
     [:div {:class (css :padding "40px")}
      [:div {:class (css :display :flex :flex-direction :column :align-items :center :text-align :center :padding-bottom "24px"
                         :font-size "18px")}
       [lock-badge (:verified mfa)]
       [:span {:id "mfa-header"} (if (:verified mfa) "Two-factor authentication enabled!" "Enable two-factor authentication")]]
      (cond
        (:recovery-codes mfa) [recovery-codes mfa email]
        (not (:verified mfa)) [verify-form mfa]
        :else [l/buttons {:class (css :justify-content :center)}
               [styled-button {:variant :primary :tint :green :size :m :on-click close} [centered "Done"]]])]]))

(defmethod root-views/modal-view* :account.state.mfa/mfa [_ & _] [mfa-modal])

;; ---------------------------------------------------------------------------
;; Create a password

(defn- create-password-modal
  "Original: the settings.account.views/create-password modal."
  []
  (let [close #(flow/dispatch :app.root.state/close-modal)
        {:keys [sending? emailed reset-url error]} (<sub :account.state.user/create-password)]
    [l/prompt {:labelledby "create-password-header" :on-close close :class (css :max-width "450px") :data-wc "create-password-dialog"}
     [:div {:class (css :padding "40px" :display :flex :flex-direction :column :align-items :center :gap "16px")}
      [l/dialog-header {:header-id "create-password-header" :title "Create a password"}]
      [:p {:class (css :text-align :center :color (v :fg-subtle) :margin 0)}
       (cond sending? "Sending…"
             error error
             emailed "We sent you an email with instructions for creating a password."
             reset-url "Choose your password on the page this link opens:")]
      (when reset-url
        [:a {:href reset-url :data-wc "create-password-link" :class (css :color (v :fg-accent-blue))} "Choose a password"])
      [styled-button {:variant :primary :tint :green :size :m :on-click close :class (css :width "100%")} [centered "Close"]]]]))

(defmethod root-views/modal-view* :settings.account.views/create-password [_ & _] [create-password-modal])

;; ---------------------------------------------------------------------------
;; Delete the account

(defn- delete-account-modal
  "Original: the settings.account.views/delete-account modal, with v1i (the
  email must be the account's) and w1i."
  []
  (let [close #(flow/dispatch :app.root.state/close-modal)
        {:keys [email]} (<sub :settings.account.views/delete-form)
        user (<sub :account.state.user/user)
        valid? (= (str/lower-case (str/trim (or email ""))) (str/lower-case (:email user)))]
    [l/prompt {:labelledby "delete-account-header" :on-close close :class (css :max-width "450px") :data-wc "delete-account-dialog"}
     [:form {:class (css :padding "40px")
             :on-submit (fn [^js e] (.preventDefault e) (when valid? (flow/dispatch :account.state.user/delete-account)))}
      [:div {:class (css :display :flex :flex-direction :column :align-items :center)}
       [:h1 {:id "delete-account-header"
             :class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "24px" :font-weight 700 :line-height 1.2
                         :text-align :center :margin-top 0 :margin-bottom "8px")}
        "Delete account " (:email user)]
       [:p {:class (css :text-align :center :color (v :fg-subtle))} "Account deletion cannot be undone."]
       [:p {:class (css :text-align :center :color (v :fg-subtle))} "Please enter your account email to confirm."]]
      [l/form-error (<sub :account.state.user/delete-error)]
      [l/input {:value email :placeholder "Account email" :aria-label "Account email" :auto-focus true
                :on-change #(flow/dispatch :settings.account.views/set-delete-email %) :class (css :margin-bottom "16px")}]
      [styled-button {:type :submit :variant :primary :tint :red :size :m :disabled? (not valid?) :class (css :width "100%")}
       [centered "Delete"]]]]))

(defmethod root-views/modal-view* :settings.account.views/delete-account [_ & _] [delete-account-modal])

;; ---------------------------------------------------------------------------
;; Confirm who you are. Original: jIe with gIe (two-factor), aIe (password) and bIe.

(defn- reauth-buttons [{:keys [submit-label disabled?]}]
  [:div {:class (css :display :flex :gap "12px" :margin-top "8px")}
   [l/cancel-button {:size :m :class (css :flex 1) :on-click #(flow/dispatch :account.state.reauth/cancel)}]
   [l/submit-button {:size :m :value submit-label :class (css :flex 1) :disabled? disabled?}]])

(defn- reauth-mfa [header-id]
  (let [recovery? (<sub :account.state.reauth/mfa-recovery?)
        {:keys [mfa-token mfa-recovery-code submitting? error]} (<sub :account.state.reauth/form)
        set-value #(flow/dispatch :account.state.reauth/set-value %1 %2)]
    [l/form {:class (css :display :flex :flex-direction :column :gap "32px")
             :on-submit #(flow/dispatch :account.state.reauth/reverify-token)}
     [l/dialog-header {:header-id header-id
                       :title (if recovery? "Two-factor recovery" "Two-factor authentication")
                       :desc (if recovery?
                               "If you can't receive two-factor authentication codes, you can enter one of your recovery codes."
                               "Enter the code shown on your two-factor authentication app.")}]
     [:div {:class (css :display :flex :flex-direction :column :gap "12px")}
      [l/form-error error]
      (if recovery?
        ^{:key :recovery} [l/input {:value mfa-recovery-code :placeholder "Recovery code" :aria-label "Recovery code" :auto-focus true
                                    :on-change #(set-value :mfa-recovery-code %)}]
        ^{:key :token} [l/input {:value mfa-token :placeholder "Two-factor code" :aria-label "Two-factor code" :auto-focus true
                                 :input-mode "numeric" :auto-complete "one-time-code" :on-change #(set-value :mfa-token %)}])
      [:a {:href "#" :class (css :text-align :center :margin-block "4px" :color (v :fg-accent-blue))
           :on-click (fn [^js e] (.preventDefault e) (flow/dispatch :account.state.reauth/flip-mfa-recovery))}
       (if recovery? "I don't have access to my recovery codes" "I don't have access to my authentication app")]
      [reauth-buttons {:submit-label "Verify" :disabled? submitting?}]]]))

(defn- reauth-password [header-id]
  (let [{:keys [password submitting? error]} (<sub :account.state.reauth/form)]
    [l/form {:class (css :display :flex :flex-direction :column :gap "32px")
             :on-submit #(flow/dispatch :account.state.reauth/reauth)}
     [l/dialog-header {:header-id header-id :title "Authentication required"
                       :desc "To access your account, enter your email and password"}]
     [:div {:class (css :display :flex :flex-direction :column :gap "12px")}
      [l/form-error error]
      [l/input {:value (:email (<sub :account.state.user/user)) :read-only true :aria-label "Email"}]
      [l/input {:value password :type :password :placeholder "Password" :aria-label "Password" :auto-focus true
                :on-change #(flow/dispatch :account.state.reauth/set-value :password %)}]
      [reauth-buttons {:submit-label "Authenticate" :disabled? submitting?}]]]))

(defn- reauth-sign-in [header-id]
  [:div {:class (css :display :flex :flex-direction :column :gap "32px")}
   [l/dialog-header {:header-id header-id :title "Authentication required"
                     :desc "To confirm it’s really you, sign in again, then try once more."}]
   [styled-button {:variant :secondary :size :m :on-click #(flow/dispatch :account.state.reauth/sign-in-again)}
    [centered "Sign in again"]]])

(defn- reauth-modal []
  [l/prompt {:labelledby "reauth-header" :on-close #(flow/dispatch :account.state.reauth/cancel)
             :class (css :border-radius "8px" :width "500px" :max-width "calc(100vw - 20px)") :data-wc "reauth-dialog"}
   [:div {:class (css :padding "40px")}
    (case (<sub :account.state.reauth/reauth-method)
      :mfa [reauth-mfa "reauth-header"]
      :password [reauth-password "reauth-header"]
      [reauth-sign-in "reauth-header"])]])

(defmethod root-views/modal-view* :account.state.reauth/reauth [_ & _] [reauth-modal])

;; ---------------------------------------------------------------------------
;; Verify an email. Original: A_i with y_i (Resend code).

(defn- resend-button [email]
  (r/with-let [sent? (r/atom false) timer (atom nil)]
    [styled-button {:variant :borderless :size :m :disabled? @sent?
                    :on-click (fn []
                                (reset! sent? true)
                                (reset! timer (js/setTimeout #(reset! sent? false) 10000))
                                (flow/dispatch :account.state.email/send-verification-email email))}
     [centered (if @sent? "Sent!" "Resend code")]]
    (finally (some-> @timer js/clearTimeout))))

(defn- verify-email-modal []
  (let [{:keys [email verify-token submitting? error]} (<sub :account.state.email/verify-form)
        close #(flow/dispatch :account.state.email/close-verify)]
    [l/prompt {:labelledby "verify-email-header" :on-close close :class (css :max-width "450px") :data-wc "verify-email-dialog"}
     [:div {:class (css :padding "40px" :display :flex :flex-direction :column :gap "16px")}
      [l/dialog-header {:header-id "verify-email-header" :title "Verify your email"}]
      [:p {:class (css :text-align :center :color (v :fg-subtle) :margin 0)}
       "We've sent you a verification code to " [:span {:class (css :color (v :fg-base))} email]]
      [l/form {:on-submit #(flow/dispatch :account.state.email/verify-email)}
       [l/form-error error]
       [l/input {:value verify-token :placeholder "6 digit code" :aria-label "Verification code" :auto-focus true
                 :input-mode "numeric" :auto-complete "one-time-code" :max-length 6
                 :on-change #(flow/dispatch :account.state.email/set-value account.state.email/verify-form-path :verify-token %)
                 :class (css :margin-bottom "16px")}]
       [l/submit-button {:value "Confirm" :size :m :class (css :width "100%")
                         :disabled? (or submitting? (not (re-matches #"\d{6}" (str/trim (or verify-token "")))))}]]
      [resend-button email]]]))

(defmethod root-views/modal-view* :account.state.email/verify [_ & _] [verify-email-modal])
