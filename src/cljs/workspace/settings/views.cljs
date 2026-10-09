(ns workspace.settings.views
  "The workspace settings dialog (server mode), in plain language whatever
  runs underneath (docs/EDITIONS.md, Workspace settings): General (rename,
  leave or delete), Members (invite by email or link, pending invitations,
  roles, removing people), Teams, Sign-in (password, single sign-on, 2FA),
  Domains (custom domains and joining by email domain, verified with a DNS
  TXT record), Billing (with billing on: upgrade through Stripe Checkout,
  the billing portal), Developers (API tokens, the MCP URL and an agent
  config) and Export & import (.boards files). Also the dialog that creates
  a workspace.

  The original's equivalents live in its account and workspace admin pages
  (workspace.invite and friends, main.js:241926-246067, 462517, 516688);
  this is a compact single-dialog version of them in the app's styles."
  (:require [account.state.user]
            [app.root.state]
            [app.api]
            [clojure.string :as str]
            [common.button :refer [styled-button button-icon]]
            [common.fancy-input :refer [fancy-input]]
            [common.reactions.state :as reactions]
            [items.model]
            [items.state]
            [reagent.core :as r]
            [settings.account.views :as account]
            [settings.layout :as l]
            [settings.ai.views :as ai-settings]
            [ai.chat.state]
            [settings.prefs.views :as prefs]
            [settings.workspace.views :as workspace-settings]
            [settings.account.integrations.views :as integrations]
            [settings.security.public-link-access :as link-access]
            [settings.prefs.notifs.views :as notifs]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]
            [workspace.settings.state :as settings]
            [workspace.state.get]))

;; Theme tokens (the original stylesheet's custom properties).
(def ^:private fg "var(--us-fg-base-3a2db074)")
(def ^:private fg-subtle "var(--us-fg-subtle-ec02c4a4)")
(def ^:private bg "var(--us-bg-base-4315fdef)")
(def ^:private bg-subtle "var(--us-bg-subtle-2de10dc3)")
(def ^:private bg-subtlest "var(--us-bg-subtlest-2beede22)")
(def ^:private border "var(--us-border-base-1a2a8605)")
(def ^:private danger "var(--us-fg-accent-danger-b6a01cf0)")
(def ^:private accent "var(--us-fg-accent-purple-4f1c4388)")
(def ^:private shadow "var(--us-shadow-strongest-1045964b)")

(def ^:private font {:font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :line-height 1.4})

(def ^:private input-style
  {:height "32px" :padding "0 10px" :border (str "1px solid " border) :border-radius "6px" :background bg
   :color fg :font-family "inherit" :min-width 0})

(def ^:private body-class
  "The settings pages' body text. Original: the 14px body type (us-f3b60761)."
  (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1.4 "us-f3b60761"))

(defn- heading
  "A section's heading. Original: $W.o8 (18px bold, 12px above and below)."
  [text]
  [l/heading {:class (css :margin-top 0)} text])

(defn- hint [& children]
  (into [:p {:class (cx body-class (css :color (v :fg-subtle) :margin-bottom "12px"))}] children))

(defn- text-input
  "A text field: the original's fancy input (as the settings' forms use, $W.jW)
  at the settings' size; `:style` places its box (its :flex and width)."
  [{:keys [value on-change on-enter style auto-focus read-only] :as props}]
  [fancy-input (merge (dissoc props :value :on-change :on-enter :style :auto-focus :read-only :type)
                      {:value (or value "") :size :s :auto-focus? auto-focus :read-only? read-only
                       :container-style (select-keys style [:flex :width :min-width :max-width])
                       :on-change #(on-change (.. % -target -value))
                       :on-key-down #(when (and on-enter (= "Enter" (.-key %))) (on-enter))})])

(defn- role-select [{:keys [value on-change disabled? options aria-label]}]
  [:select {:value value :disabled disabled? :aria-label aria-label
            :style (assoc input-style :height "32px" :padding "0 6px" :border-radius "4px")
            :on-change #(on-change (.. % -target -value))}
   (for [[v label] (or options [["admin" "Admin"] ["member" "Member"] ["commenter" "Commenter"] ["viewer" "Viewer"]])]
     ^{:key v} [:option {:value v} label])])

(defn- button [props & children]
  (into [styled-button (merge {:variant :secondary :size :s} props)] children))

(defn- primary [props & children]
  (into [styled-button (merge {:variant :primary :tint :purple :size :s} props)] children))

(defn- row
  "A row of a list: the original's rows (S4) without their card's padding."
  [& children]
  (into [:div {:class (cx (css :display :flex :align-items :center :gap "8px" :padding-block "12px"
                               :border-bottom-color (v :border-subtle) :border-bottom-width "1px" :border-bottom-style :solid)
                          [(css "&:last-child" {:border-style :none})])}]
        children))

(defn- person
  "A person's name over their email. Original: the members list's name cell (Ldi/Mdi with Gdi)."
  [{:keys [name email]}]
  [:div {:class (css :flex 1 :min-width 0)}
   [:div {:class (css :font-weight 500 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap)} (or (not-empty name) email)]
   (when (and email (not-empty name) (not= name email))
     [:div {:class (cx body-class (css :color (v :fg-subtle)))} email])])

(defn- get-value [k] (<sub ::settings/get k))

;; ---------------------------------------------------------------------------
;; Members

(defn- remove-member-panel
  "Removing a member: with an offboarding folder, when their Private files
  move there. Original: the remove dialog with its offboarding choice."
  [{:keys [user-id email delay] :as removing}]
  (let [offboarding? (<sub :workspace.state.get/workspace-data [:user-offboarding :enabled?])]
    [:div {:role :dialog :aria-label (str "Remove " email) :data-wc "remove-member-panel"
           :style {:margin "12px 0" :padding "14px" :border (str "1px solid " border) :border-radius "8px"}}
     [:div {:style {:font-weight 600 :margin-bottom "8px"}} (str "Remove " email "?")]
     (when offboarding?
       [:div {:role :radiogroup :aria-label "When to move their files" :style {:margin-bottom "8px"}}
        [:p {:style {:margin "0 0 6px"}} "You have an offboarding folder enabled. When would you like to move the user's files?"]
        (for [[v label] [["move-now" "Now"] ["move-later" "In 72 hours"] ["leave-files" "Leave files alone"]]]
          ^{:key v}
          [:label {:style {:display :flex :align-items :center :gap "6px" :margin "4px 0"}}
           [:input {:type :radio :name "offboarding-delay" :value v :checked (= v delay)
                    :on-change #(flow/dispatch ::settings/set-value :removing (assoc removing :delay v))}]
           label])])
     [hint "This cannot be undone."]
     [:div {:style {:display :flex :gap "8px"}}
      [styled-button {:variant :primary :tint :red :size :s :on-click #(settings/remove-member! user-id (when offboarding? delay))} "Remove"]
      [button {:on-click #(flow/dispatch ::settings/set-value :removing nil)} "Cancel"]]]))

(defn- invite-form []
  (r/with-let [email (r/atom "") role (r/atom "member")]
    (let [invite (get-value :invite)
          submit #(do (settings/invite! @email @role) (reset! email ""))]
      [:div {:style {:margin-bottom "20px"}}
       [heading "Invite people"]
       [:div {:style {:display :flex :gap "8px"}}
        [text-input {:value @email :on-change #(reset! email %) :on-enter submit :placeholder "Email address"
                     :aria-label "Email address" :style (assoc input-style :flex 1)}]
        [role-select {:value @role :on-change #(reset! role %) :aria-label "Invite as"
                      ;; Editors who may invite (allow-invites "all") invite up to editors.
                      :options (cond-> [["member" "Member"] ["commenter" "Commenter"] ["viewer" "Viewer"]]
                                 (<sub :workspace.state.get/admin?) (->> (cons ["admin" "Admin"]) vec))}]
        [primary {:on-click submit :disabled? (str/blank? @email)} "Invite"]]
       (when invite
         [:div {:style {:margin-top "10px" :padding "10px" :background bg-subtlest :border-radius "6px"}
                :data-invite-url (:url invite)}
          [:div {:style {:font-size "13px" :margin-bottom "6px"}}
           (when (:resent? invite) "Invite resent. ")
           ;; Without email on the server, the link is the invitation: pass it on.
           (if (:emailed? invite)
             [:span {:data-wc :invite-emailed} "We emailed " [:b (:email invite)] " an invitation. You can also send them this link:"]
             [:span {:data-wc :invite-link-only} "Send " [:b (:email invite)] " this link to join the workspace:"])]
          [:div {:style {:display :flex :gap "8px"}}
           [:input {:read-only true :value (:url invite) :aria-label "Invite link"
                    :style (assoc input-style :flex 1) :on-focus #(.select (.-target %))}]
           [button {:on-click #(some-> js/navigator .-clipboard (.writeText (:url invite)))} "Copy link"]]])])))

(defn- members-tab []
  (r/with-let [_ (settings/load-members!)]
    (let [admin? (<sub :workspace.state.get/admin?)
          me (<sub :account.state.user/user-id)
          my-role (:role (<sub :workspace.state.get/active-workspace))]
      [:div
       (when (<sub :workspace.state.get/can-invite?) [invite-form])
       (when (and admin? (seq (get-value :role-requests)))
         [:div {:style {:margin-bottom "20px"} :data-wc "role-requests"}
          [heading "Editor access requests"]
          (for [{:keys [user-id name email] :as r} (get-value :role-requests)]
            ^{:key (str user-id)}
            [row
             [person r]
             [:span {:style {:color fg-subtle :font-size "13px"}} "wants to be an editor"]
             [primary {:on-click #(settings/resolve-role-request! user-id true) :aria-label (str "Approve " email)} "Approve"]
             [button {:on-click #(settings/resolve-role-request! user-id false) :aria-label (str "Deny " email)} "Deny"]])])
       [heading "Members"]
       (for [{:keys [user-id role] :as m} (get-value :members)]
         ^{:key (str user-id)}
         [row
          [person m]
          (if (and admin? (not= role "owner") (not= user-id me))
            [role-select {:value role :aria-label (str "Role of " (:email m))
                          :options (cond-> [["admin" "Admin"] ["member" "Member"] ["commenter" "Commenter"] ["viewer" "Viewer"]]
                                     (= my-role "owner") (conj ["owner" "Owner"]))
                          :on-change #(settings/update-member! user-id %)}]
            [:span {:style {:color fg-subtle :font-size "13px" :text-transform :capitalize}}
             (str role (when (= user-id me) " (you)"))])
          (when (and admin? (not= role "owner") (not= user-id me))
            [button {:on-click #(flow/dispatch ::settings/set-value :removing {:user-id user-id :email (:email m) :delay "move-later"})
                     :aria-label (str "Remove " (:email m))} "Remove"])])
       (when-let [removing (get-value :removing)] [remove-member-panel removing])
       (when (seq (get-value :invitations))
         [:div {:style {:margin-top "20px"}}
          [heading "Pending invitations"]
          (for [{:keys [invitation-id email role invited-by] expired? :expired? :as invitation} (get-value :invitations)]
            ^{:key (str invitation-id)}
            [row
             [person {:email email :name nil}]
             [:span {:style {:color (if expired? danger fg-subtle) :font-size "13px"} :data-wc "invitation-status"}
              (if expired? "Invite expired" "Invited")
              (when invited-by (str " by " invited-by))]
             [:span {:style {:color fg-subtle :font-size "13px" :text-transform :capitalize}} role]
             [button {:on-click #(settings/resend-invitation! invitation) :aria-label (str "Resend " email)} "Resend"]
             [button {:on-click #(settings/revoke-invitation! invitation-id) :aria-label (str (if expired? "Remove expired invitation for " "Revoke ") email)}
              (if expired? "Remove" "Revoke")]])])])))

;; ---------------------------------------------------------------------------
;; Teams

(defn- private-checkbox [{:keys [checked? on-change label]}]
  [:label {:style {:display :flex :align-items :center :gap "6px" :font-size "13px" :cursor :pointer}}
   [:input {:type :checkbox :data-wc "team-private" :checked (boolean checked?) :on-change #(on-change (.. % -target -checked))}]
   label])

(defn- team-home-setting
  "The board or doc the team opens on. Original: team.state.home (Mai, Kai:
  Set as team home, Remove as team home)."
  [{:keys [team-id section-id home-item-id]} admin?]
  (let [files (->> (vals (<sub :items.state/parent-children section-id))
                   (filter #(and (= :file (:item-type %)) (not (:deleted %))))
                   (sort-by items.model/item-label))
        home (some #(when (= home-item-id (:item-id %)) %) files)]
    [:div {:style {:display :flex :align-items :center :gap "8px" :padding "8px 0"} :data-wc "team-home-setting"}
     [:div {:style {:flex 1}}
      [:div {:style {:font-weight 500}} "Team home"]
      [:div {:style {:color fg-subtle :font-size "12px"}}
       (if home (str "Opens on " (items.model/item-label home)) "The board or doc the team opens on")]]
     (when admin?
       [:<>
        [:select {:value (str (or home-item-id "")) :aria-label "Team home" :style (assoc input-style :width "200px")
                  :on-change #(let [v (.. % -target -value)]
                                (settings/update-team! team-id {:home-item-id (when (seq v) (uuid v))}))}
         [:option {:value ""} (if (seq files) "None" "No boards in the team yet")]
         (for [f files] ^{:key (str (:item-id f))} [:option {:value (str (:item-id f))} (items.model/item-label f)])]
        (when home
          [button {:on-click #(settings/update-team! team-id {:home-item-id nil})} "Remove as team home"])])]))

(defn- default-role-setting
  "Original: FQi (Default member role)."
  [{:keys [team-id default-role]} admin?]
  [:div {:style {:display :flex :align-items :center :gap "8px" :padding "8px 0"} :data-wc "team-default-role"}
   [:div {:style {:flex 1}}
    [:div {:style {:font-weight 500}} "Default member role"]
    [:div {:style {:color fg-subtle :font-size "12px"}} "Default access for non-members and new joiners."]]
   [role-select {:value (or default-role "editor") :disabled? (not admin?) :aria-label "Default member role"
                 :options [["editor" "Editor"] ["viewer" "Viewer"]]
                 :on-change #(settings/update-team! team-id {:default-role %})}]])

(defn- team-detail [{:keys [team-id name members] private? :private? admin? :admin? :as team}]
  (r/with-let [adding (r/atom "")]
    (let [workspace-members (get-value :members)
          me (<sub :account.state.user/user-id)
          in-team (set (map :user-id members))
          candidates (remove #(in-team (:user-id %)) workspace-members)]
      [:div {:style {:margin-top "16px" :padding "12px" :border (str "1px solid " border) :border-radius "8px"}
             :aria-label (str "Team " name)}
       [:div {:style {:display :flex :align-items :center :margin-bottom "8px" :gap "8px"}}
        [:div {:style {:flex 1 :font-weight 600}} name]
        (if admin?
          [:<>
           [private-checkbox {:checked? private? :label "Private: only its members see its boards"
                              :on-change #(settings/update-team! team-id {:private? %})}]
           [button {:on-click #(settings/delete-team! team-id) :tint :red} "Delete team"]]
          [:span {:style {:color fg-subtle :font-size "13px"}} (if private? "Private team" "Open team")])
        (when (in-team me)
          [button {:on-click #(settings/leave-team! team-id) :data-wc "leave-team"} "Leave team"])]
       [team-home-setting team admin?]
       [default-role-setting team admin?]
       (for [{:keys [user-id role] :as m} members]
         ^{:key (str user-id)}
         [row [person m]
          (if admin?
            [role-select {:value role :aria-label (str "Team role of " (:email m))
                          :options [["admin" "Team admin"] ["member" "Editor"] ["viewer" "Viewer"]]
                          :on-change #(settings/update-team-member! team-id user-id %)}]
            [:span {:style {:color fg-subtle :font-size "13px" :text-transform :capitalize}}
             (case role "member" "editor" "admin" "team admin" role)])
          (when admin?
            [button {:on-click #(settings/remove-team-member! team-id user-id) :aria-label (str "Remove " (:email m) " from team")}
             "Remove"])])
       (when-let [error (get-value :team-error)] [:div {:role :alert :style {:color danger :margin-top "8px"}} error])
       (when (and admin? (seq candidates))
         [:div {:style {:display :flex :gap "8px" :margin-top "10px"}}
          [:select {:value @adding :aria-label "Add to team" :style (assoc input-style :flex 1)
                    :on-change #(reset! adding (.. % -target -value))}
           [:option {:value ""} "Add a member…"]
           (for [{:keys [user-id name email]} candidates]
             ^{:key (str user-id)} [:option {:value (str user-id)} (or (not-empty name) email)])]
          [primary {:disabled? (str/blank? @adding)
                    :on-click #(do (settings/add-team-member! team-id (uuid @adding)) (reset! adding ""))}
           "Add"]])])))

(defn- teams-tab
  "The workspace's teams: all teams (open and the private ones the user may
  see) with search, joining an open team, creating one, and managing a team.
  Original: the All teams page (team.views.all-teams, KZi) with its search."
  []
  (r/with-let [_ (do (settings/load-teams!) (settings/load-members!))
               name (r/atom "")
               private? (r/atom false)
               search (r/atom "")]
    (let [submit #(do (settings/create-team! @name @private?) (reset! name "") (reset! private? false))
          open (get-value :team)
          teams (get-value :teams)
          q (str/lower-case (str/trim @search))
          shown (filter #(or (str/blank? q) (str/includes? (str/lower-case (str (:name %))) q)) teams)]
      [:div
       [heading (str "All teams (" (count teams) ")")]
       [hint "Teams group people in the workspace, so boards can be shared with them together."]
       [:div {:style {:display :flex :gap "8px" :margin-bottom "12px"}}
        [text-input {:value @search :on-change #(reset! search %) :placeholder "Search teams"
                     :aria-label "Search teams" :style (assoc input-style :flex 1)}]]
       [:div {:style {:display :flex :gap "8px" :margin-bottom "12px"}}
        [text-input {:value @name :on-change #(reset! name %) :on-enter submit :placeholder "Team name"
                     :aria-label "Team name" :style (assoc input-style :flex 1)}]
        [primary {:on-click submit :disabled? (str/blank? @name)} "Create team"]]
       [:div {:style {:margin-bottom "12px"}}
        [private-checkbox {:checked? @private? :label "Private team" :on-change #(reset! private? %)}]]
       (for [{:keys [team-id name member-count] private? :private? member? :member? :as team} shown]
         ^{:key (str team-id)}
         [row
          [:div {:style {:flex 1 :font-weight 500} :data-wc "team-row"} name
           (when private? [:span {:style {:color fg-subtle :font-size "12px" :margin-left "8px"}} "Private"])]
          [:span {:style {:color fg-subtle :font-size "13px"}} (str member-count (if (= 1 member-count) " member" " members"))]
          (when (and (not member?) (not private?))
            [primary {:on-click #(settings/join-team! team-id) :aria-label (str "Join " name)} "Join team"])
          (when (:section-id team)
            [button {:on-click #(settings/open-team! team) :aria-label (str "Open " name)} "Open"])
          [button {:on-click #(settings/load-team! team-id) :selected? (= team-id (:team-id open))} "Manage"]])
       (when (and (seq teams) (empty? shown)) [hint "No teams match."])
       (when open [team-detail open])])))

;; ---------------------------------------------------------------------------
;; Billing

(defn- money [cents]
  (let [cents (or cents 0)]
    (str (when (neg? cents) "−") "$" (.toLocaleString (/ (js/Math.abs cents) 100) "en-US" #js {:minimumFractionDigits 2 :maximumFractionDigits 2}))))

(defn- price
  ([cents] (price cents "month"))
  ([cents interval] (str (money cents) (if (= "year" interval) "/year" "/month"))))

(defn- date [secs]
  (when (and secs (pos? secs))
    (.toLocaleDateString (js/Date. (* 1000 secs)) "en-US" #js {:year "numeric" :month "long" :day "numeric"})))

(def ^:private plan-names {"solo" "Boards Solo" "teams" "Boards Team" "trial" "Trial" "custom" "Custom"})
(defn- plan-label [plan interval]
  (str (get plan-names plan plan) (when interval (if (= "year" interval) " (yearly)" " (monthly)"))))

(defn- plan-summary
  "What a plan change does, before confirming it. Original: the plan
  preview of settings.plans (workspace.state.sub/plan-preview)."
  [{when* :when :keys [loading? plan interval amount-due-cents subtotal-cents tax-cents total-cents lines
           next-amount-cents next-date starts blocked] :as preview}]
  (let [busy? (get-value :billing-busy?)]
    [:div {:data-wc "plan-summary" :role :region :aria-label "Plan change summary"
           :style {:margin-top "16px" :padding "14px" :border (str "1px solid " border) :border-radius "8px" :background bg-subtlest}}
     [:div {:style {:font-weight 600 :margin-bottom "8px"}} "Switch to " (plan-label plan interval)]
     (cond
       loading? [hint "Working out the changes…"]

       (= "now" when*)
       [:div
        (for [[i {:keys [description amount-cents]}] (map-indexed vector lines)]
          ^{:key i} [:div {:style {:display :flex :justify-content :space-between :gap "12px" :font-size "13px" :color fg-subtle}}
                     [:span description] [:span (money amount-cents)]])
        [:div {:style {:display :flex :justify-content :space-between :margin-top "8px"}} [:span "Subtotal"] [:span (money subtotal-cents)]]
        [:div {:style {:display :flex :justify-content :space-between}} [:span "Tax"] [:span (money tax-cents)]]
        [:div {:style {:display :flex :justify-content :space-between :font-weight 600}} [:span "Due today"]
         [:span {:data-wc "amount-due"} (money (or amount-due-cents total-cents))]]
        [hint "The change starts now; the difference for the rest of this period is charged to your card on file. Then "
         (price next-amount-cents interval) (when-let [d (date next-date)] (str " from " d)) "."]]

       :else
       [:div
        [:p {:style {:margin "0 0 6px"}} "Nothing is charged now."]
        [hint "You keep your current plan until " (date starts) "; then it changes to " (plan-label plan interval) " at "
         (price next-amount-cents interval) ". There's no refund for the rest of this period."]])
     (when blocked [:div {:role :alert :style {:color danger :margin "6px 0"}} blocked])
     (when-not loading?
       [:div {:style {:display :flex :gap "8px" :margin-top "8px"}}
        [primary {:disabled? (or busy? (some? blocked)) :on-click #(settings/switch-plan! preview)}
         (if (= "now" when*) "Confirm and pay" "Confirm downgrade")]
        [button {:on-click settings/close-preview!} "Keep current plan"]])]))

(defn- subscription-status
  "Renews or ends on a date, a downgrade waiting. Original: settings.billing (sub status)."
  [{:keys [subscription pending-change]}]
  (when-let [{:keys [plan interval status cancel-at-period-end period-end amount-cents]} subscription]
    [:div {:data-wc "subscription-status" :style {:margin "8px 0 0"}}
     [:p {:style {:margin "0 0 4px"}} (plan-label plan interval) " · " (price amount-cents interval)
      (when (and status (not= status "active")) (str " · " status))]
     (cond
       cancel-at-period-end
       [:div {:style {:display :flex :align-items :center :gap "8px"}}
        [hint "Ends on " (date period-end) ". After that the workspace is read-only."]
        [button {:on-click settings/resume-subscription!} "Resume subscription"]]

       pending-change
       [:div {:style {:display :flex :align-items :center :gap "8px"}}
        [hint "Changes to " (plan-label (:plan pending-change) (:interval pending-change)) " on " (date (:starts pending-change)) "."]
        [button {:on-click settings/cancel-downgrade!} "Cancel downgrade"]]

       :else [hint "Renews on " (date period-end) "."])]))

(defn- cancel-section [{:keys [subscription]}]
  (let [confirm? (get-value :cancel-confirm?)]
    (when (and subscription (not (:cancel-at-period-end subscription)) (not= "canceled" (:status subscription)))
      [:div {:style {:margin-top "20px"}}
       (if confirm?
         [:div {:data-wc "cancel-summary" :style {:padding "14px" :border (str "1px solid " border) :border-radius "8px"}}
          [:div {:style {:font-weight 600 :margin-bottom "6px"}} "Cancel the subscription?"]
          [hint "Nothing more is charged. The workspace keeps " (plan-label (:plan subscription) nil) " until "
           (date (:period-end subscription)) "; after that it is read-only until you subscribe again. There's no refund for the rest of this period."]
          [:div {:style {:display :flex :gap "8px"}}
           [styled-button {:variant :primary :tint :red :size :s :disabled? (get-value :billing-busy?)
                           :on-click settings/cancel-subscription!} "Cancel subscription"]
           [button {:on-click #(flow/dispatch ::settings/set-value :cancel-confirm? false)} "Keep subscription"]]]
         [styled-button {:variant :secondary :tint :red :size :s
                         :on-click #(flow/dispatch ::settings/set-value :cancel-confirm? true)}
          "Cancel subscription…"])])))

(def ^:private plan-features
  "What each plan includes (docs/PRICING.md, \"Chosen pricing\"). Viewers,
  commenters and guests are always free."
  {"solo" ["One editor; viewers and commenters free" "Unlimited boards and docs" "10 GB storage" "25 AI credits a month"]
   "teams" ["10 editor seats; viewers, commenters and guests free" "10 more seats for $500 a year, up to 250"
            "Single sign-on (OIDC and SAML) and full history" "10 GB storage and 25 AI credits a month per seat, pooled"]})

(defn- plan-action
  "Choose (Checkout, without a subscription), or Switch (with one)."
  [p name {:keys [subscription]} current-plan]
  (cond
    (and subscription (= p (:plan subscription)) (not= "canceled" (:status subscription)))
    [:span {:style {:color accent :font-weight 500}} "Your plan"]

    (and subscription (not= "canceled" (:status subscription)))
    [button {:on-click #(settings/preview-plan! p "year") :aria-label (str "Switch to " name)} "Switch"]

    :else [primary {:on-click #(settings/checkout! p "year") :aria-label (str "Choose " name)} (str "Choose " name)]))

(defn- plan-card [{:keys [plan title price-line note action]}]
  [:div {:data-plan-option plan
         :style {:flex "1 1 0" :min-width "200px" :padding "14px" :border (str "1px solid " border) :border-radius "8px"
                 :display :flex :flex-direction :column :gap "6px"}}
   [:div {:style {:font-weight 600}} title]
   [:div {:style {:font-size "15px"}} price-line]
   (when note [:div {:style {:color fg-subtle :font-size "12px"}} note])
   (into [:ul {:style {:margin "4px 0" :padding-left "18px" :color fg-subtle :font-size "13px"}}]
         (for [f (get plan-features plan)] [:li f]))
   [:div {:style {:margin-top :auto}} action]])

(defn- trial-status [{:keys [plan trial-ends lapsed]}]
  (when (= "trial" plan)
    [:div {:data-wc "trial-status" :role (when lapsed :alert)
           :style {:margin "8px 0" :padding "10px 12px" :border-radius "8px" :background bg-subtlest}}
     (if lapsed
       [:<> [:b "Your trial has ended."] " The workspace is read-only until you choose Solo or Team; nothing is deleted."]
       (let [days (js/Math.max 0 (js/Math.ceil (/ (- (.getTime (js/Date. trial-ends)) (js/Date.now)) 86400000)))]
         [:<> [:b (str "Trial: " days (if (= 1 days) " day" " days") " left.")]
          " Team features with 3 editors, 5 GB and 25 AI credits. Choose a plan to keep going."]))]))

(defn- seats-bar
  "Editor seats used of those purchased, and buying 10 more."
  [{{:keys [used purchased packs-next]} :seats {:keys [cents can-buy? max-seats]} :pack :as info}]
  (when purchased
    (let [full? (>= used purchased)]
      [:div {:data-wc "seats" :style {:margin-top "16px"}}
       [:div {:style {:font-weight 600}} "Editor seats"]
       [:div {:role :meter :aria-valuenow used :aria-valuemax purchased :aria-label "Editor seats used"
              :style {:height "8px" :border-radius "4px" :background bg-subtlest :margin "6px 0" :overflow :hidden}}
        [:div {:style {:height "100%" :width (str (min 100 (* 100 (/ used (max 1 purchased)))) "%")
                       :background (if full? danger accent)}}]]
       [hint (str used " of " purchased " seats used. Viewers, commenters and guests are free and don't use a seat.")
        (when packs-next
          (str " From " (date (/ (.getTime (js/Date. (:from packs-next))) 1000)) ": "
               (+ 10 (* 10 (:packs packs-next))) " seats."))]
       (when can-buy?
         [:div {:style {:display :flex :gap "8px" :align-items :center}}
          (if (< purchased max-seats)
            [primary {:on-click #(settings/set-seat-packs! (inc (get-in info [:seats :packs])))}
             (str "Buy 10 more seats (" (money cents) " a year)")]
            [hint "250 seats is the most for Team."])
          (when (pos? (get-in info [:seats :packs]))
            [button {:on-click #(settings/set-seat-packs! (dec (get-in info [:seats :packs])))} "Remove 10 seats at renewal"])])])))

(defn- compare-plans
  "Solo and Team, both by the year. Original: settings.plans."
  [plan {:keys [prices editors free-members] :as billing-info}]
  (let [solo (first (filter #(= "solo" (:plan %)) prices))
        team (first (filter #(= "teams" (:plan %)) prices))]
    [:div {:data-wc "compare-plans" :style {:margin-top "16px"}}
     [:p {:style {:margin "0 0 10px"}} [:b "Viewers and commenters are free on every plan."]
      " Seats are for the people who edit: " editors (if (= 1 editors) " editor" " editors") " here now"
      (when (pos? (or free-members 0)) (str ", and " free-members " free"))]
     [:div {:style {:display :flex :gap "10px" :flex-wrap :wrap}}
      (when solo
        [plan-card {:plan "solo" :title "Solo" :price-line (str (money (:price-cents solo)) " a year")
                    :note "One editor, billed yearly"
                    :action [plan-action "solo" "Solo" billing-info plan]}])
      (when team
        [plan-card {:plan "teams" :title "Team" :price-line (str (money (:price-cents team)) " a year")
                    :note "10 editor seats, billed yearly. $5 per seat a month."
                    :action [plan-action "teams" "Team" billing-info plan]}])]]))

(defn- storage-section
  "Extra storage in blocks of 100 GB, billed with the plan."
  [{{:keys [blocks block-gb block-month-cents limit can-buy?]} :storage}]
  (r/with-let [n (r/atom nil)]
    (let [shown (or @n blocks 0)]
      [:div {:data-wc "storage-addon" :style {:margin-top "16px"}}
       [:div {:style {:font-weight 600}} "Storage"]
       [hint (str "Your plan's storage" (when (pos? blocks) (str " plus " (* blocks block-gb) " GB extra")) ": "
                  (when limit (str (js/Math.round (/ limit 1024 1024 1024)) " GB")) ". "
                  "Extra storage is " (money block-month-cents) " a month per " block-gb " GB (billed yearly with the plan), close to what it costs us.")]
       (when can-buy?
         [:div {:style {:display :flex :align-items :center :gap "8px"}}
          [button {:aria-label "Fewer storage blocks" :disabled? (zero? shown) :on-click #(reset! n (max 0 (dec shown)))} "−"]
          [:span {:data-wc "storage-blocks"} (str shown " × " block-gb " GB")]
          [button {:aria-label "More storage blocks" :on-click #(reset! n (inc shown))} "+"]
          (when (not= shown blocks)
            [primary {:on-click #(do (settings/set-storage-blocks! shown) (reset! n nil))} "Save"])])])))

(defn- ai-credits-section
  "This month's AI credits and buying more."
  [{credits :ai-credits}]
  (let [{:keys [allowance used left bought-left renews pack-credits pack-cents can-buy?]} credits]
    (when (and credits (not (:unlimited? credits)))
      [:div {:data-wc "ai-credits" :style {:margin-top "16px"}}
       [:div {:style {:font-weight 600}} "AI credits"]
       [hint (str (js/Math.floor left) " left: " (js/Math.max 0 (- allowance used)) " of this month's " allowance
                  (when (pos? bought-left) (str ", and " (js/Math.floor bought-left) " bought (kept until used)"))
                  ". The allowance renews on " (date (/ (.getTime (js/Date. renews)) 1000)) ".")]
       (when can-buy?
         [button {:on-click #(settings/buy-ai-credits! 1)} (str "Buy " pack-credits " credits for " (money pack-cents))])])))

(defn- billing-tab []
  (r/with-let [_ (settings/load-plan!)]
    (let [{:keys [billing plan status entitlement] :as info} (get-value :plan)
          admin? (<sub :workspace.state.get/admin?)
          billing-info (get-value :billing-info)
          preview (get-value :plan-preview)]
      [:div
       [heading "Plan and billing"]
       (cond
         (nil? info) [hint "Loading…"]
         (not billing) [hint "Billing is off on this server: every workspace has every feature."]
         :else
         [:div
          [:p {:style {:margin "0 0 6px"}} "Current plan: "
           [:b {:data-plan plan} (case plan "teams" "Team" "solo" "Solo" "trial" "Trial" "custom" "Custom" plan)]
           (when (and status (not= status "active") (not= plan "trial")) (str " (" status ")"))]
          [trial-status entitlement]
          (when (and (:lapsed entitlement) (not= "trial" plan))
            [:div {:role :alert :style {:margin "8px 0"}}
             "The subscription has ended: the workspace is read-only until you choose a plan. Nothing is deleted."])
          (when-let [notice (get-value :notice)] [hint notice])
          (when (and admin? billing-info) [subscription-status billing-info])
          (when (and admin? billing-info) [seats-bar billing-info])
          (cond
            (= "custom" plan) [hint "This workspace has a custom plan. Contact us to change it."]
            (and admin? billing-info (seq (:prices billing-info))) [compare-plans plan billing-info]
            :else [hint "Viewers and commenters are free on every plan. Ask an admin to choose the plan."])
          (when preview [plan-summary preview])
          (when (and admin? billing-info) [storage-section billing-info])
          (when (and admin? billing-info) [ai-credits-section billing-info])
          (when (and admin? billing-info) [cancel-section billing-info])
          (when (and admin? billing-info (:near-cap? billing-info) (:contact-url billing-info))
            [:p {:data-wc "enterprise-contact"} "More than 250 editors? "
             [:a {:href (:contact-url billing-info) :style {:color accent}} "Contact us for a custom plan, invoicing or an SLA"] "."])
          (when admin?
            [:div {:style {:margin-top "16px"}}
             [button {:on-click settings/manage-billing!} "Manage billing"]
             [hint "Invoices, payment methods and tax details are in Stripe's billing portal."]])])])))

;; ---------------------------------------------------------------------------
;; Domains

(defn- domains-tab []
  (r/with-let [_ (settings/load-domains!)
               domain (r/atom "")
               kind (r/atom (if (app.api/platform?) "host" "join"))]
    (let [admin? (<sub :workspace.state.get/admin?)
          ;; Serving the app on a workspace's own domain is the platform's (app.api/platform?).
          host? (<sub :app.api/platform?)
          submit #(do (settings/add-domain! @domain @kind) (reset! domain ""))]
      [:div
       [heading (if host? "Custom domains" "Email domains")]
       (if host?
         [hint "Serve the workspace on your own domain, or let everyone with an email address at your domain join it. "
          "Each domain is verified with a DNS TXT record."]
         [hint "Let everyone with an email address at your domain join this workspace. "
          "Each domain is verified with a DNS TXT record."])
       (when admin?
         [:div {:style {:display :flex :gap "8px" :margin-bottom "12px"}}
          [text-input {:value @domain :on-change #(reset! domain %) :on-enter submit :placeholder "boards.example.com"
                       :aria-label "Domain" :style (assoc input-style :flex 1)}]
          (when host?
            [role-select {:value @kind :on-change #(reset! kind %) :aria-label "Domain use"
                          :options [["host" "Serve the app"] ["join" "Join by email"]]}])
          [primary {:on-click submit :disabled? (str/blank? @domain)} "Add domain"]])
       (when-let [notice (get-value :notice)] [hint notice])
       (for [{:keys [domain kind verify-token verified]} (get-value :domains)]
         ^{:key domain}
         [:div {:style {:padding "10px 0" :border-bottom (str "1px solid " border)} :data-domain domain}
          [:div {:style {:display :flex :align-items :center :gap "8px"}}
           [:div {:style {:flex 1}}
            [:div {:style {:font-weight 500}} domain]
            [:div {:style {:color fg-subtle :font-size "12px"}}
             (if (= "join" kind) "People with this email domain can join" "Serves the app")]]
           (if verified
             [:span {:style {:color "var(--us-fg-accent-green-86c68edc)" :font-weight 500}} "Verified"]
             [:span {:style {:color fg-subtle}} "Not verified"])
           (when (and admin? (not verified)) [button {:on-click #(settings/verify-domain! domain)} "Verify"])
           (when admin? [button {:on-click #(settings/delete-domain! domain) :aria-label (str "Remove " domain)} "Remove"])]
          (when-not verified
            [:div {:style {:margin-top "8px" :padding "8px" :background bg-subtlest :border-radius "6px" :font-size "12px"
                           :font-family "ui-monospace,monospace"}}
             [:div "Add a TXT record:"]
             [:div {:data-txt-name true} (str "_boards-verify." domain)]
             [:div {:data-txt-value true} (str "boards-verify=" verify-token)]
             (when (= "host" kind)
               [:div {:style {:margin-top "4px"}} (str "and point " domain " (CNAME) at " js/location.hostname)])])])])))

;; ---------------------------------------------------------------------------
;; General

(defn- general-tab []
  (r/with-let [workspace (<sub :workspace.state.get/active-workspace)
               name (r/atom (:name workspace))]
    (let [{:keys [role]} (<sub :workspace.state.get/active-workspace)
          admin? (<sub :workspace.state.get/admin?)
          me (<sub :account.state.user/user-id)]
      [:div
       [heading "Workspace"]
       [:div {:style {:display :flex :gap "8px" :margin-bottom "20px"}}
        [text-input {:value @name :on-change #(reset! name %) :aria-label "Workspace name" :disabled (not admin?)
                     :style (assoc input-style :flex 1) :on-enter #(settings/rename-workspace! @name)}]
        (when admin? [primary {:on-click #(settings/rename-workspace! @name)} "Rename"])]
       (when-let [notice (get-value :notice)] [hint notice])
       [workspace-settings/identity-settings]
       (when admin? [link-access/link-access-setting])
       (if (= "owner" role)
         [:div
          [heading "Delete workspace"]
          [hint "Deleting the workspace removes it for everyone."]
          [button {:tint :red :on-click #(when (js/confirm "Delete this workspace for everyone?") (settings/delete-workspace!))}
           "Delete workspace"]]
         [:div
          [heading "Leave workspace"]
          [button {:tint :red :on-click #(settings/leave-workspace! me)} "Leave workspace"]])])))

;; ---------------------------------------------------------------------------
;; Sign-in

(defn- toggle [{:keys [label checked? on-change disabled? description]}]
  [:label {:style {:display :flex :gap "10px" :align-items :flex-start :padding "10px 0"
                   :border-bottom (str "1px solid " border) :cursor (if disabled? :default :pointer)}}
   [:input {:type :checkbox :checked (boolean checked?) :disabled disabled? :aria-label label
            :style {:margin-top "3px"} :on-change #(on-change (.. % -target -checked))}]
   [:div [:div {:style {:font-weight 500}} label]
    (when description [:div {:style {:color fg-subtle :font-size "13px"}} description])]])

(def ^:private provider-kinds
  [["google" "Google" "People sign in with their Google account."]
   ["microsoft" "Microsoft" "People sign in with their Microsoft work or school account."]
   ["oidc" "Other single sign-on (OpenID Connect)" "Okta, Auth0, Keycloak, …"]
   ["saml" "SAML" "For identity providers that only speak SAML."]])

(defn- provider-setup
  "The fields an identity provider needs, and a save button."
  [provider current]
  (r/with-let [fields (r/atom (select-keys current [:client-id :client-secret :issuer :metadata-url]))]
    (let [field (fn [k label placeholder]
                  [:div {:style {:display :flex :gap "8px" :align-items :center :margin-top "6px"}}
                   [:span {:style {:width "120px" :font-size "13px" :color fg-subtle}} label]
                   [text-input {:value (get @fields k) :on-change #(swap! fields assoc k %) :placeholder placeholder
                                :aria-label label :style (assoc input-style :flex 1)}]])]
      [:div {:style {:padding "4px 0 10px 26px"}}
       (if (= "saml" provider)
         [field :metadata-url "Metadata URL" "https://idp.example.com/metadata"]
         [:<>
          (when (= "oidc" provider) [field :issuer "Issuer URL" "https://login.example.com"])
          [field :client-id "Client ID" ""]
          [field :client-secret "Client secret" ""]])
       [:div {:style {:margin-top "8px"}}
        [primary {:on-click #(settings/update-sign-in! {:providers [(merge {:provider provider :enabled? true} @fields)]})}
         "Save"]]])))

(defn- sign-in-tab []
  (r/with-let [_ (settings/load-sign-in!)
               open (r/atom nil)]
    (let [{:keys [providers] :as sign-in} (get-value :sign-in)
          by-provider (into {} (map (juxt :provider identity)) providers)
          admin? (<sub :workspace.state.get/admin?)
          opened @open]
      [:div
       [heading "Sign-in"]
       [hint "How people sign in to this workspace."]
       (when-let [notice (get-value :notice)] [hint notice])
       (if (get-value :sign-in-unsupported?)
         [hint settings/not-yet " Everyone signs in with the server's sign-in page for now."]
         [:div
          [toggle {:label "Email and password" :checked? (:password? sign-in) :disabled? (not admin?)
                   :description "People can sign in with an email address and a password."
                   :on-change #(settings/update-sign-in! {:password? %})}]
          [toggle {:label "Require two-factor authentication" :checked? (:require-2fa? sign-in) :disabled? (not admin?)
                   :description "Everyone sets up an authenticator app or a security key."
                   :on-change #(settings/update-sign-in! {:require-2fa? %})}]
          [:div {:style {:margin-top "20px"}} [heading "Single sign-on"]]
          (when-let [uri (:redirect-uri sign-in)]
            [hint "When you register Boards with the provider, use this redirect URL: "
             [:code {:data-redirect-uri true :style {:user-select :all}} uri]])
          (for [[id label description] provider-kinds
                :when (or (nil? (:kinds sign-in)) (some #{id} (:kinds sign-in)) (get by-provider id))
                :let [current (get by-provider id)]]
            ^{:key id}
            [:div {:style {:border-bottom (str "1px solid " border)}}
             [:div {:style {:display :flex :align-items :center :gap "8px" :padding "10px 0"}}
              [:div {:style {:flex 1}} [:div {:style {:font-weight 500}} label]
               [:div {:style {:color fg-subtle :font-size "13px"}} description]]
              (if (:enabled? current)
                [:span {:style {:color "var(--us-fg-accent-green-86c68edc)" :font-weight 500}} "On"]
                [:span {:style {:color fg-subtle}} "Off"])
              (when admin?
                (if (:enabled? current)
                  [button {:on-click #(settings/update-sign-in! {:providers [{:provider id :enabled? false}]})
                           :aria-label (str "Turn off " label)} "Turn off"]
                  [button {:on-click #(swap! open (fn [o] (when-not (= o id) id))) :aria-label (str "Set up " label)}
                   "Set up"]))]
             (when (= id opened) [provider-setup id current])])])])))

;; ---------------------------------------------------------------------------
;; Developers

(defn- copy-field [label value]
  [:div {:style {:display :flex :gap "8px" :margin "6px 0"}}
   [:input {:read-only true :value value :aria-label label :style (assoc input-style :flex 1)
            :on-focus #(.select (.-target %))}]
   [button {:on-click #(some-> js/navigator .-clipboard (.writeText value))} "Copy"]])

(defn- agent-config [mcp-url token]
  (js/JSON.stringify
   (clj->js {:mcpServers {:boards {:type "http" :url mcp-url
                                   :headers {:Authorization (str "Bearer " (or token "<your API token>"))}}}})
   nil 2))

(defn- developers-tab []
  (r/with-let [_ (settings/load-tokens!)
               name (r/atom "")]
    (let [mcp-url (str js/location.origin "/mcp")
          new-token (get-value :new-token)
          workspace-id (<sub :workspace.state.get/active-workspace-id)]
      [:div
       [heading "AI agents and the API"]
       [hint "Agents such as Claude can read and edit your boards through the MCP endpoint, with an API token."]
       [:div {:style {:font-size "13px" :font-weight 500}} "MCP URL"]
       [copy-field "MCP URL" mcp-url]
       [:div {:style {:margin-top "20px"}} [heading "API tokens"]]
       [:div {:style {:display :flex :gap "8px" :margin-bottom "8px"}}
        [text-input {:value @name :on-change #(reset! name %) :placeholder "Token name, e.g. Claude"
                     :aria-label "Token name" :style (assoc input-style :flex 1)
                     :on-enter #(do (settings/create-token! @name) (reset! name ""))}]
        [primary {:on-click #(do (settings/create-token! @name) (reset! name ""))} "Create token"]]
       (when new-token
         [:div {:style {:padding "10px" :background bg-subtlest :border-radius "6px" :margin-bottom "10px"}}
          [:div {:style {:font-size "13px"}} "Copy the token now: it won't be shown again."]
          [copy-field "New API token" new-token]])
       (for [{:keys [token-id name] :as t} (get-value :tokens)
             :when (= workspace-id (:workspace-id t))]
         ^{:key (str token-id)}
         [row [:div {:style {:flex 1 :font-weight 500}} name]
          [:span {:style {:color fg-subtle :font-size "12px"}}
           (if-let [used (:last-used t)] (str "Last used " (subs used 0 10)) "Never used")]
          [button {:on-click #(settings/revoke-token! token-id) :aria-label (str "Revoke " name)} "Revoke"]])
       [:div {:style {:margin-top "20px"}} [heading "Agent configuration"]]
       [hint "Paste this into your agent's MCP settings (for Claude Code: .mcp.json)."]
       [:pre {:data-agent-config true
              :style {:padding "10px" :background bg-subtlest :border-radius "6px" :font-size "12px"
                      :font-family "ui-monospace,monospace" :white-space :pre-wrap :margin 0}}
        (agent-config mcp-url new-token)]
       ;; Apps connected by signing in (OAuth), e.g. Claude.ai's connectors.
       [integrations/connected-apps]])))

;; ---------------------------------------------------------------------------
;; Export & import

(defn- export-tab []
  (let [admin? (<sub :workspace.state.get/admin?)]
    [:div
     [heading "Export"]
     [hint "Download every board and folder of this workspace as a .boards file. "
      "It opens in any Boards: another workspace, another server or the desktop app."]
     [primary {:on-click settings/export!} "Export workspace"]
     [:div {:style {:margin-top "24px"}} [heading "Import"]]
     [hint "Add the boards from a .boards file (or an older Boards backup) to this workspace. "
      "Importing makes copies: nothing here is replaced."]
     (when-let [notice (get-value :notice)] [hint notice])
     [:label {:style {:display :inline-block}}
      [:input {:type :file :accept ".boards,.zip,.json" :aria-label "Import a .boards file" :disabled (not admin?)
               :on-change #(do (settings/import! (aget (.. % -target -files) 0)) (set! (.. % -target -value) ""))}]]]))

;; ---------------------------------------------------------------------------
;; Custom emojis (the original's settings.emojis.views, /settings/custom-emojis)

(defn- emoji-name-from-file
  "A name for a picture: its file name's base, as the emoji pattern allows."
  [file-name]
  (let [base (-> (or file-name "") (str/replace #"\.[^.]*$" "") str/lower-case (str/replace #"[^a-z0-9_-]+" "-") (str/replace #"^-+|-+$" ""))]
    (subs base 0 (min 32 (count base)))))

(defn- add-emoji-form []
  (r/with-let [name (r/atom "") file (r/atom nil) error (r/atom nil) busy? (r/atom false)]
    (let [valid? (and @file (reactions/valid-name? @name) (not @busy?))
          submit (fn []
                   (when valid?
                     (reset! busy? true)
                     (reset! error nil)
                     (flow/dispatch :common.reactions.state/add-custom-emoji @name @file
                                    (fn [message]
                                      (reset! busy? false)
                                      (if message
                                        (reset! error message)
                                        (do (reset! name "") (reset! file nil)))))))]
      [:div {:style {:margin-bottom "20px"}}
       [heading "Add an emoji"]
       [hint "A PNG, JPEG, GIF or WebP picture up to 512 KB. Names are 2 to 32 letters, numbers, dashes or underscores."]
       [:div {:style {:display :flex :gap "8px" :align-items :center :flex-wrap :wrap}}
        [:input {:type :file :accept "image/png,image/jpeg,image/gif,image/webp" :aria-label "Emoji picture"
                 :on-change (fn [e]
                              (let [f (aget (.. e -target -files) 0)]
                                (reset! file f)
                                (when (and f (str/blank? @name)) (reset! name (emoji-name-from-file (.-name f))))))}]
        [text-input {:value @name :on-change #(reset! name (str/lower-case %)) :on-enter submit :placeholder "name"
                     :aria-label "Emoji name" :id "custom-emoji-name-input" :style (assoc input-style :width "180px")}]
        [primary {:on-click submit :disabled? (not valid?)} "Add emoji"]]
       (when (and (not (str/blank? @name)) (not (reactions/valid-name? @name)))
         [hint "Use 2 to 32 lowercase letters, numbers, dashes or underscores."])
       (when @error [:div {:role :alert :style {:color danger :margin-top "8px"}} @error])])))

(defn- emojis-tab []
  (r/with-let [_ (flow/dispatch :common.reactions.state/fetch-custom-emojis true)]
    (let [emojis (<sub :common.reactions.state/custom-emojis)
          admin? (<sub :workspace.state.get/admin?)
          me (<sub :account.state.user/user-id)]
      [:div
       (when (<sub :workspace.state.get/editor?) [add-emoji-form])
       [heading "Custom emojis"]
       (if (empty? emojis)
         [hint "No custom emojis yet."]
         (for [{:keys [emoji-id name url created-by]} emojis]
           ^{:key (str emoji-id)}
           [row
            [:img {:src url :alt (str ":" name ":") :style {:width "28px" :height "28px" :object-fit :contain}}]
            [:div {:style {:flex 1 :min-width 0}} (str ":" name ":")]
            (when (or admin? (and (= (str created-by) (str me)) (<sub :workspace.state.get/editor?)))
              [button {:on-click #(flow/dispatch :common.reactions.state/delete-custom-emojis [emoji-id])
                       :aria-label (str "Delete :" name ":")} "Delete"])]))])))

;; ---------------------------------------------------------------------------
;; The dialog

(defn- tabs []
  (cond-> [[:account "Account settings"] [:prefs "Preferences"]]
    ;; Bring your own AI: the person's own key, and the workspace's.
    (<sub :ai.chat.state/available?) (conj [:my-ai "My AI"])
    true (into [[:general "General"] [:members "Members"] [:teams "Teams"] [:guests "Guests"] [:security "Security"]
           [:uploads "Uploads"]])
    ;; Usage and cost accounting is the platform's (app.api/platform?).
    (<sub :app.api/platform?) (conj [:usage "Usage"])
    true (conj [:sign-in "Sign-in"] [:domains "Domains"])
    (<sub :ai.chat.state/available?) (conj [:ai "AI"])
    (<sub :app.api/billing?) (conj [:billing "Billing"])
    true (conj [:notifications "Notifications"] [:emojis "Custom emojis"] [:developers "Developers"] [:export "Export & import"])))

(defn- create-workspace []
  (r/with-let [name (r/atom "")]
    (let [submit #(settings/create-workspace! @name)]
      [:div {:style {:padding "24px"}}
       [heading "Create a workspace"]
       [hint "A workspace has its own boards, members and plan."]
       [:div {:style {:display :flex :gap "8px"}}
        [text-input {:value @name :on-change #(reset! name %) :on-enter submit :placeholder "Workspace name"
                     :aria-label "Workspace name" :auto-focus true :style (assoc input-style :flex 1)}]
        [primary {:on-click submit :disabled? (str/blank? @name)} "Create workspace"]]])))

(defn- close-button
  "Original: FT (the modals' close button)."
  []
  [styled-button {:aria {:label "Close"} :on-click #(flow/dispatch ::settings/close-settings) :size :tiny :variant :borderless
                  :class (cx (css :height "32px" :padding 0 :position :absolute :right "8px" :top "8px" :width "32px" :z-index 1)
                             (css :color (v :fg-subtler))
                             [(css "&:not(:disabled):hover" {:color (v :fg-base)})])}
   [button-icon :close-16]])

(defn- tab-button
  "A tab of the settings: a navbar row's size and colors. Original: the navbar's
  link rows (their 32px height, 4px radius and 14px medium type)."
  [id label selected?]
  [:button {:type :button :role :tab :aria-selected selected?
            :on-click #(flow/dispatch ::settings/set-tab id)
            :class (cx (css :display :flex :align-items :center :width "100%" :height "32px" :padding-inline "12px"
                            :border-radius "4px" :text-align :left :cursor :pointer :font-family "Dinsical,system-ui,sans-serif"
                            :font-size "14px" :font-weight 500 :line-height 1)
                       (if selected?
                         (css :background-color (v :bg-subtle) :color (v :fg-base))
                         (cx (css :color (v :fg-subtle)) [(css "&:hover" {:background-color (v :bg-subtlest)})])))}
   label])

(defn- dialog []
  (let [tab (<sub ::settings/tab)
        workspace (<sub :workspace.state.get/active-workspace)
        error (<sub ::settings/get :error)]
    ;; Above the agent panel (997), which opens it (AI keys, credits); below the modals (1000) it opens.
    [:div {:class (css :position :fixed :inset 0 :z-index 999 :display :flex :align-items :center :justify-content :center)
           :style {:background "rgba(15, 20, 30, .45)"}
           :on-mouse-down #(when (= (.-target %) (.-currentTarget %)) (flow/dispatch ::settings/close-settings))
           :on-key-down #(when (and (= "Escape" (.-key %)) (not (flow/sub @flow/app-db :app.root.state/current-modal?)))
                           (flow/dispatch ::settings/close-settings))}
     ;; One size whatever the tab, so switching tabs doesn't move the dialog: 760 by 640 at most,
     ;; 16px from a small window's edges. The modal card's colors, radius and shadow (YAj).
     [:div {:role :dialog :aria-label (if (= :create tab) "Create a workspace" "Workspace settings")
            :class (cx body-class (css :position :relative :background-color (v :bg-modal) :color (v :fg-base)
                                       :border-radius "10px" :box-shadow (v :shadow-strongest-elevated) :display :flex :overflow :hidden))
            :style (when-not (= :create tab)
                     {:width "min(760px, calc(100vw - 32px))" :height "min(640px, calc(100vh - 32px))"})}
      [close-button]
      (if (= :create tab)
        [create-workspace]
        [:<>
         [:nav {:role :tablist
                :class (css :display :flex :flex-direction :column :gap "2px" :width "200px" :flex-shrink 0 :padding-block "16px" :padding-inline "8px"
                            :overflow-y :auto :background-color (v :bg-panel)
                            :border-right-color (v :border-subtle) :border-right-width "1px" :border-right-style :solid)}
          [:div {:class (css :padding-inline "12px" :padding-bottom "12px" :font-weight 700 :overflow :hidden
                             :text-overflow :ellipsis :white-space :nowrap)}
           (:name workspace)]
          (for [[id label] (tabs)]
            ^{:key id} [tab-button id label (= id tab)])]
         [:div {:role :tabpanel :class (css :flex 1 :min-width 0 :padding "24px" :padding-right "44px" :overflow-y :auto)}
          (when error
            [:div {:role :alert :class (css :color (v :fg-accent-danger) :margin-bottom "12px" :font-weight 500)} error])
          (case tab
            :members ^{:key :members} [members-tab]
            :teams ^{:key :teams} [teams-tab]
            :billing ^{:key :billing} [billing-tab]
            :domains ^{:key :domains} [domains-tab]
            :general ^{:key :general} [general-tab]
            :sign-in ^{:key :sign-in} [sign-in-tab]
            :developers ^{:key :developers} [developers-tab]
            :export ^{:key :export} [export-tab]
            :emojis ^{:key :emojis} [emojis-tab]
            :account ^{:key :account} [account/page]
            :prefs ^{:key :prefs} [prefs/page]
            :security ^{:key :security} [workspace-settings/security-page]
            :guests ^{:key :guests} [workspace-settings/guests-page]
            :uploads ^{:key :uploads} [workspace-settings/uploads-page]
            :usage ^{:key :usage} [workspace-settings/usage-page]
            :notifications ^{:key :notifications} [notifs/notification-settings]
            :ai ^{:key :ai} [ai-settings/page :workspace]
            :my-ai ^{:key :my-ai} [ai-settings/page :personal]
            nil)]])]]))

(defn settings-layer
  "The settings dialog, when open (server mode only)."
  []
  (when (and (app.api/server-mode?) (<sub ::settings/open?))
    [dialog]))
