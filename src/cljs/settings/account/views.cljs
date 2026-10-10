(ns settings.account.views
  "Account settings: Profile (photo, name, email), Security (password,
  two-factor authentication with recovery codes), the workspaces you belong
  to, the workspaces your email domain may join, and the danger zone
  (leave the workspace, delete the account); with the dialogs for setting
  up two-factor authentication, creating a password, deleting the account
  and confirming who you are. Original: settings.account.views (G1i with
  r1i, p1i, h1i, g1i and z1i; main.js:370037-370923, 516552-516640) and the
  modals C0i (two-factor), jIe (re-authentication, main.js:249641-249748),
  which are in settings.account.modals."
  (:require [account.state.email]
            [account.state.joinable-workspaces]
            [app.api :as api]
            [account.state.mfa]
            [account.state.reauth]
            [account.state.user]
            [app.root.state]
            [clojure.string :as str]
            [common.avatar :refer [avatar]]
            [common.button :refer [styled-button centered]]
            [common.icon]
            [common.menu :as menu]
            [navbar.views.workspace :refer [workspace-avatar]]
            [reagent.core :as r]
            [settings.account.photo.state]
            [settings.layout :as l]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]
            [workspace.settings.state]
            [workspace.state.get]
            [workspace.state.members]))

(def ^:private body-text
  (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400 :line-height 1 "us-65b66b62"))

(defn- user-avatar [user size]
  [avatar {:avatar {:user-id (:user-id user) :name (:name user) :photo-url (:photo-url user)
                    :initials (str/upper-case (subs (or (not-empty (:name user)) (:email user) "?") 0 1))}
           :size size}])

;; ---------------------------------------------------------------------------
;; Profile

(defn- photo-row
  "Original: L0i."
  [user]
  (r/with-let [file-input (atom nil)]
    [l/row {}
     [l/label {:class (css :align-self :center)} "Photo"]
     [l/value {:action (if (:photo-url user) "Change" "Upload") :action-wc :upload-photo
               :class (css :align-items :center)
               :on-action #(some-> @file-input .click)}
      [:div {:class (css :flex-grow 1) :data-wc "profile-photo"}
       [user-avatar user 32]
       [:input {:type "file" :accept ".jpg, .jpeg, .png, .gif, .svg, .webp, .avif" :aria-label "Profile photo"
                :ref #(when % (reset! file-input %)) :class (css :display :none)
                :on-change (fn [^js e]
                             (flow/dispatch :settings.account.photo.state/update-photo (aget (.. e -target -files) 0))
                             (set! (.. e -target -value) ""))}]]
      (when (:photo-url user)
        [styled-button {:size :xs :class (css :margin-right "12px") :variant :secondary :tint :red
                        :on-click #(flow/dispatch :settings.account.photo.state/remove-photo)}
         [centered "Remove"]])]]))

(defn- name-row
  "Original: k1i."
  [user]
  (let [{:keys [active? first-name last-name submitting? error]} (<sub :account.state.user/name-form)
        set-value #(flow/dispatch :account.state.user/set-form-value account.state.user/name-form-path %1 %2)]
    [l/row {}
     [l/label {} "Name"]
     (if active?
       [l/form {:class (css :flex-grow 1) :on-submit #(flow/dispatch :account.state.user/update-name)}
        [l/form-error error]
        [l/field-label {:for "first-name"} "First name"]
        [l/input {:id "first-name" :auto-complete "given-name" :auto-focus true :value first-name
                  :on-change #(set-value :first-name %) :class (css :margin-bottom "16px")}]
        [l/field-label {:for "family-name"} "Last name"]
        [l/input {:id "family-name" :auto-complete "family-name" :value last-name
                  :on-change #(set-value :last-name %) :class (css :margin-bottom "16px")}]
        [l/buttons {:class (css :gap "8px")}
         [l/submit-button {:value "Save" :class (css :width "80px") :disabled? (or submitting? (str/blank? first-name))}]
         [l/cancel-button {:class (css :width "80px") :on-click #(flow/dispatch :account.state.user/hide-name-form)}]]]
       [l/value {:action "Change" :action-wc :change-name :class (css :min-width 0 :flex-basis 0)
                 :on-action #(flow/dispatch :account.state.user/show-name-form)}
        [l/text {:id "account-name"} (:name user)]])]))

(defn- popup
  "A small menu under its button, closed by a click outside. Original: $W.AQ."
  [open? & items]
  (when @open?
    [:<>
     [:div {:class (css :position :fixed :inset 0 :z-index 1) :on-click #(reset! open? false)}]
     (into [:div {:role :menu
                  :class (css :position :absolute :right 0 :top "100%" :z-index 2 :min-width "220px" :padding "6px"
                              :border-radius "8px")
                  :style {:background "var(--us-bg-menu-elevated-78ed26b8, #fff)"
                          :color "var(--us-fg-base-elevated-88b39708)"
                          :box-shadow "0 6px 24px rgba(0,0,0,.18)"}
                  :on-click #(reset! open? false)}]
           items)]))

(defn- email-menu
  "Make default, Verify email, Remove. Original: L_i."
  [{:keys [email default? email-confirmed]} open?]
  [popup open?
   (when (and (not default?) email-confirmed)
     [menu/menu-item {:title "Make default" :icon :obj-star-outline-20
                      :on-click #(flow/dispatch :account.state.email/change-primary-email email)}])
   (when-not email-confirmed
     [menu/menu-item {:title "Verify email" :icon :check-2-20
                      :on-click #(flow/dispatch :account.state.email/send-verification-email email)}])
   (when-not default?
     [menu/menu-item {:title "Remove" :icon :remove-round-outline-20
                      :on-click #(flow/dispatch :account.state.email/remove-email email)}])])

(defn- email-badge [text tooltip]
  [:span {:title tooltip
          :class (cx body-text (css :color (v :fg-subtler) :margin-left "8px" :flex-shrink 0))}
   text])

(defn- chevron
  "The select-like button's chevron, pushed to the end. Original: $W.a9d."
  []
  [:div {:class "us-65f8c5c3 us-687a0a88 us-095ad1d2 us-e86e1d3e"} [common.icon/icon {:icon :chevron-down-12}]])

(defn- email-entry
  "One email: the menu (when there's something to do), Default, or Verify.
  Original: S_i with Q_i and P_i."
  [{:keys [email default? email-confirmed] :as info}]
  (r/with-let [open? (r/atom false)]
    (let [pending? (<sub :account.state.email/pending email)
          menu? (or (not default?) (not email-confirmed))]
      [:div {:class (css :display :flex :align-items :center :position :relative :min-width 0 :margin-bottom "8px")
             :data-wc "account-email" :data-email email}
       (if menu?
         [:span {:role :button :tab-index 0 :aria-haspopup "menu" :aria-label (str "Email options for " email)
                 :class (cx body-text (css :cursor :pointer :min-width 0 :overflow :hidden :text-overflow :ellipsis))
                 :on-click #(swap! open? not)
                 :on-key-down (fn [^js e] (when (#{"Enter" " "} (.-key e)) (.preventDefault e) (swap! open? not)))}
          email
          [:span {:class (css :display :inline-block :position :relative :padding-left "8px")}
           (if pending?
             "…"
             ;; Original: R_i, an 8px chevron.
             [common.icon/icon {:icon :chevron-down-16 :width 8 :height 8
                                :class (css :display :inline-block :margin-right "12px" :margin-left "2px")}])]]
         [:span {:class (cx body-text (css :min-width 0 :overflow :hidden :text-overflow :ellipsis))} email])
       (when default?
         [email-badge "Default" "The default email is where monthly product updates are sent. It’s also used as a fallback if an email connected to a workspace is removed."])
       (when-not email-confirmed
         [:button {:type :button :class (cx body-text (css :margin-left "8px" :cursor :pointer :color (v :fg-accent-blue)))
                   :style {:border "none" :background "none" :padding 0}
                   :title "Verify your email address to confirm that it's receiving emails correctly."
                   :on-click #(flow/dispatch :account.state.email/send-verification-email email)}
          "Verify"])
       [email-menu info open?]])))

(defn- add-email-form
  "Original: N_i."
  []
  (let [{:keys [email submitting? error]} (<sub :account.state.email/add-form)]
    [l/form {:class (css :flex-grow 1 :margin-top "8px") :on-submit #(flow/dispatch :account.state.email/add-email)}
     [l/form-error error]
     [l/input {:value email :type :email :placeholder "name@example.com" :aria-label "New email" :auto-focus true
               :on-change #(flow/dispatch :account.state.email/set-value account.state.email/add-form-path :email %)
               :class (css :margin-bottom "16px")}]
     [l/buttons {:class (css :gap "8px")}
      [l/submit-button {:value "Add" :class (css :width "80px") :disabled? (or submitting? (str/blank? email))}]
      [l/cancel-button {:class (css :width "80px") :on-click #(flow/dispatch :account.state.email/hide-email-form)}]]]))

(defn- email-row
  "Original: V_i."
  [user]
  (let [emails (<sub :account.state.email/sorted-user-emails)
        adding? (:active? (<sub :account.state.email/add-form))]
    [l/row {:data-wc "account-emails"}
     [l/label {:class (css :flex-shrink 0)} "Email"]
     [l/value {:action (when-not adding? "Add email") :action-wc :add-email
               :on-action #(flow/dispatch :account.state.email/show-add-email-form)}
      [:div {:class (css :display :flex :flex-direction :column :min-width 0 :flex-grow 1)}
       (for [e emails] ^{:key (:email e)} [email-entry e])
       (when adding?
         (if (or (:has-password user) (not= "builtin" (:auth user)))
           [add-email-form]
           [:p {:class (cx body-text (css :color (v :fg-subtle)))} "To add additional emails, please create a password."]))]]]))

(defn- profile [user]
  [l/section
   [l/heading {} "Profile"]
   [l/card {:data-wc "your-info"}
    [photo-row user]
    [name-row user]
    [email-row user]]
   (when-let [error (<sub :settings.account.photo.state/error)]
     [:div {:role :alert :class (css :color (v :fg-accent-danger) :margin-top "8px")} error])])

;; ---------------------------------------------------------------------------
;; Security

(defn- password-row
  "Original: o1i."
  [user]
  (let [{:keys [active? old-password new-password submitting? error done?]} (<sub :account.state.user/password-form)
        set-value #(flow/dispatch :account.state.user/set-form-value account.state.user/password-form-path %1 %2)
        builtin? (= "builtin" (:auth user))]
    [l/row {:id "change-password"}
     [l/label {} "Password"]
     (cond
       active?
       [l/form {:class (css :flex-grow 1) :on-submit #(flow/dispatch :account.state.user/update-password)}
        [l/form-error error]
        [l/field-label {:for "password"} "Old password"]
        [l/input {:id "password" :type :password :auto-complete "current-password" :auto-focus true :value old-password
                  :on-change #(set-value :old-password %) :class (css :margin-bottom "16px")}]
        [l/field-label {:for "new-password"} "New password"]
        [l/input {:id "new-password" :type :password :auto-complete "new-password" :min-length 8 :max-length 64
                  :value new-password :on-change #(set-value :new-password %) :class (css :margin-bottom "16px")}]
        (if (api/email?)
          [:a {:href "/auth/login?forgot=1" :class (css :display :block :margin-bottom "16px" :color (v :fg-accent-blue))}
           "Forgot your password?"]
          [:p {:data-wc :forgot-ask-admin :class (css :margin-bottom "16px")}
           "Forgot your password? Ask an admin of your workspace for a reset link."])
        [l/buttons {:class (css :margin-top "5px" :gap "8px")}
         [l/submit-button {:value "Save" :class (css :width "80px")
                           :disabled? (or submitting? (str/blank? old-password) (< (count new-password) 8))}]
         [l/cancel-button {:class (css :width "80px") :on-click #(flow/dispatch :account.state.user/hide-password-form)}]]]

       (:has-password user)
       [l/value {:action "Change" :action-wc :change-password :on-action #(flow/dispatch :account.state.user/show-password-form)}
        [l/text {:class (css :margin-top "4px")} (if done? "Password changed" "********")]]

       builtin?
       [styled-button {:variant :primary :tint :green :size :xs
                       :on-click #(do (flow/dispatch :account.state.user/create-password)
                                      (flow/dispatch :app.root.state/set-modal-view ::create-password))}
        [centered "Create a password"]]

       :else
       [l/value {} [l/text {} "You sign in with your identity provider."]])]))

(defn- enabled-check
  "Original: s0i."
  []
  [:svg {:width 16 :height 16 :class (css :fill (v :fg-subtler) :margin-right "5px")}
   [:path {:d "M8 16A8 8 0 1 0 8 0a8 8 0 0 0 0 16Zm4.019-10.092a1 1 0 0 0-1.638-1.149l-3.506 5L5.42 8.61a1 1 0 1 0-1.24 1.57l2.286 1.805a1 1 0 0 0 1.438-.21l4.115-5.867Z"
           :fill-rule :evenodd :clip-rule :evenodd}]])

(defn- two-factor-row
  "Original: u0i with t0i."
  [user]
  (r/with-let [_ (flow/dispatch :account.state.mfa/list-mfas)]
    (when (and (:has-password user) (= "builtin" (:auth user)))
      [l/row {:data-wc "two-factor"}
       [l/label {} "Two-factor"]
       (if (or (:verified (<sub :account.state.mfa/mfa)) (:totp-enabled user))
         [l/value {:class (css :display :flex :position :relative) :action "Disable" :action-wc :disable-2fa
                   :on-action #(flow/dispatch :account.state.mfa/remove-mfa)}
          [l/text {}
           [:div {:class (cx body-text (css :display :flex :align-items :center))} [enabled-check] "Enabled"]
           (when-let [error (<sub :account.state.mfa/remove-error)]
             [:div {:role :alert :class (css :color (v :fg-accent-danger) :margin-top "8px")} error])]]
         [l/value {}
          [styled-button {:variant :primary :tint :green :size :xs :on-click #(flow/dispatch :account.state.mfa/add-mfa)}
           [centered "Enable two-factor authentication"]]])])))

(defn- security [user]
  [l/section
   [l/heading {} "Security"]
   [l/card {:data-wc "security"}
    [password-row user]
    [two-factor-row user]]])

;; ---------------------------------------------------------------------------
;; Workspaces

(defn- workspace-name-cell
  "Original: b1i."
  [workspace]
  [:div {:class (css :display :flex :align-items :center :min-width 0)}
   [workspace-avatar workspace 24]
   [:span {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0")
                      (css :color (v :fg-base) :min-width 0 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap :margin-left "6px"))}
    (:name workspace)]])

(defn- workspace-email
  "The email a workspace uses, with a menu of the verified ones. Original: Y0i with X0i and V0i."
  [workspace]
  (r/with-let [open? (r/atom false)]
    (let [email (<sub :account.state.email/workspace-email (:workspace-id workspace))
          verified (<sub :account.state.email/verified-emails)]
      [:div {:class (css :position :relative :min-width 0)}
       [styled-button {:variant :secondary :size :xs :on-click #(swap! open? not)
                       :class (css :max-width "100%" :margin-left :auto :flex-shrink 1)
                       :aria-label (str "Email for " (:name workspace))}
        [:div {:class (css :display :flex :align-items :center :min-width 0 :overflow :hidden)}
         [:span {:class (cx "us-dae0b73e us-7abbff65 us-bc32e561" (css :overflow :hidden :text-overflow :ellipsis :white-space :nowrap))} email]]
        [chevron]]
       [popup open?
        (for [e verified]
          ^{:key e}
          [menu/menu-item {:title e :icon (when (= e email) :check-2-20)
                           :on-click #(when (not= e email)
                                        (flow/dispatch :account.state.email/update-member-email (:workspace-id workspace) e))}])
        [menu/menu-separator]
        [menu/menu-item {:title "Add new email…" :icon :add-20
                         :on-click #(flow/dispatch :account.state.email/show-add-email-form)}]]])))

(defn- workspace-row
  "Original: c1i."
  [workspace _email]
  [l/row {:class (css :position :relative :align-items :center) :data-wc "current-workspace"}
   [l/text {:class (css :flex-shrink 1 :flex-basis "50%" :min-width 0 :display :flex :align-items :center :padding-right "16px")}
    [workspace-name-cell workspace]
    (when (:admin workspace)
      [:span {:class (cx body-text (css :color (v :fg-subtler) :margin-left "6px" :flex-shrink 0))} "(Admin)"])]
   [:div {:class (css :flex :auto :flex-basis "50%" :min-width 0 :display :flex :justify-content :flex-end)}
    [workspace-email workspace]]])

(defn- workspaces [user]
  [l/section
   [l/heading {} "Workspaces you belong to"]
   [l/card {:id "workspaces" :data-wc "workspaces"}
    (for [w (remove :guest (<sub :workspace.state.get/workspaces))]
      ^{:key (str (:workspace-id w))} [workspace-row w (:email user)])]])

(defn- member-photos [workspace-id]
  (let [photos (<sub :account.state.joinable-workspaces/member-photos workspace-id)]
    (when (seq photos)
      (into [:div {:class (css :display :flex :margin-left "8px")}]
            (for [p photos]
              ^{:key (str (:user-id p))}
              [:span {:class (css :margin-left "-4px")}
               [user-avatar p 20]])))))

(defn- joinable-row
  "Original: f1i with d1i."
  [{:keys [workspace-id workspace-name member-count]}]
  [l/row {:class (css :height "60px" :align-items :center) :data-wc "joinable-workspace"}
   [l/text {:class (css :display :flex :align-items :center :overflow :hidden :padding-right "16px")}
    [workspace-name-cell {:workspace-id workspace-id :name workspace-name}]
    [:span {:class (cx body-text (css :color (v :fg-subtler) :margin-left "6px" :flex-shrink 0))}
     (str member-count (if (= 1 member-count) " member" " members"))]
    [member-photos workspace-id]]
   [styled-button {:disabled? (<sub :account.state.joinable-workspaces/pending? workspace-id) :variant :primary :tint :green :size :xs
                   :on-click #(flow/dispatch :account.state.joinable-workspaces/join-workspace workspace-id)}
    [centered "Join workspace"]]])

(defn- joinable-workspaces
  "Original: g1i."
  []
  (r/with-let [_ (flow/dispatch :account.state.joinable-workspaces/load-joinable-workspaces)]
    (when-let [joinable (seq (<sub :account.state.joinable-workspaces/joinable-workspaces))]
      [l/section
       [l/heading {} "Joinable workspaces"]
       [l/card {:data-wc "joinable-workspaces"}
        (for [w joinable] ^{:key (str (:workspace-id w))} [joinable-row w])]
       (when-let [error (<sub :account.state.joinable-workspaces/error)]
         [:div {:role :alert :class (css :color (v :fg-accent-danger) :margin-top "8px")} error])])
    (finally (flow/dispatch :account.state.joinable-workspaces/teardown))))

;; ---------------------------------------------------------------------------
;; Danger zone

(defn- danger-zone
  "Original: z1i. The last admin can't leave."
  [user]
  (let [active (<sub :workspace.state.get/active-workspace)
        me (:user-id user)
        members (some-> (<sub :workspace.state.members/members (:workspace-id active)) vals)
        last-admin? (and (:admin active)
                         (or (nil? members)
                             (= 1 (count (filter #(#{"admin" "owner"} (:role %)) members)))))]
    [l/section
     [l/heading {} "Danger zone"]
     [l/card {}
      (when (and active (not (:guest active)))
        [l/danger-row {:label "Workspace access" :action "Leave workspace" :disabled? (or last-admin? (= "owner" (:role active)))
                       :on-action #(when (js/confirm (str "Leave " (:name active) "?"))
                                     (workspace.settings.state/leave-workspace! me))}
         [workspace-name-cell active]])
      [l/danger-row {:label "Account deletion" :action "Delete account"
                     :on-action #(flow/dispatch ::show-delete-popup)}
       [:div {:class (css :display :flex :align-items :center :gap "6px" :min-width 0)}
        [user-avatar user 24]
        [:span {:class (cx body-text (css :color (v :fg-base) :min-width 0 :overflow :hidden :text-overflow :ellipsis))}
         (:email user)]]]]]))

;; Deleting the account opens a dialog (settings.account.modals) asking for the account's email.
(flow/reg-sub ::delete-form ::delete-form)

(flow/reg-event ::show-delete-popup
                ;; Original: u1i.
                (fn [db] (-> (assoc db ::delete-form {:email ""}) (app.root.state/set-modal-view ::delete-account))))

(flow/reg-event ::set-delete-email (fn [db email] (assoc-in db [::delete-form :email] email)))

(defn page
  "The Account settings page. Original: G1i."
  []
  (let [user (<sub :account.state.user/user)]
    [:div {:data-wc "account-settings" :class (css :max-width "600px")}
     [profile user]
     [security user]
     [workspaces user]
     [joinable-workspaces]
     [danger-zone user]]))
