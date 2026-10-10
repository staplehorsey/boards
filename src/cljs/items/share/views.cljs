(ns items.share.views
  "The share menu's Share tab for a board or folder, as the original lays it
  out (lUf: eUf, the link options, hUf with gUf and qTf):

  - **Copy link**: the item's one address. Who it opens for is set only by
    the permissions below. For a board, \"Include board position\" and \"Open
    in presentation mode\" change what it copies (and copy it).
  - **Permissions**, \"Inherited from\" the folder it is in (or Reset, once
    the item has a setting of its own): who can open it. The workspace's
    people (you, the workspace's or team's editors and viewers, or the
    workspace's members), and anyone with a link, with its password and
    anonymous comments or edits under it.
  - **Invite**: a role and \"name or email\", suggesting the workspace's
    members and teams; then the people and teams it is shared with, each
    with its role (or Remove).
  - **Access requests**, from people who asked for it.

  Server mode only; the local editions' Share button explains that sharing
  needs a server (local.sync-views)."
  (:require [account.state.user]
            [app.api]
            [app.root.state]
            [board.present.state]
            [board.viewport.main.state]
            [board.viewport.state]
            [board.views.embed :as embed]
            [clojure.string :as str]
            [command.registry :as registry]
            [app.root.views :as root-views]
            [common.avatar :refer [avatar]]
            [common.button :as button]
            [common.fancy-input :refer [fancy-input]]
            [common.fixed-menu :as fixed-menu]
            [common.icon :refer [icon]]
            [common.link :refer [link]]
            [common.select :as select]
            [items.export.views :as export-views]
            [items.model :as model]
            [items.share.state :as state]
            [items.state]
            [items.state.access]
            [items.url]
            [items.url.opts :as opts]
            [items.views.meta :as meta]
            [items.views.titlebar :as titlebar]
            [local.sync-views :as sync-views]
            [red.keyboard.views :as kb]
            [reagent.core :as r]
            [settings.layout :as l]
            [team.state.workspace-teams]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]
            [workspace.settings.state]
            [workspace.state.get]
            [workspace.state.members]))

(defn- close! [] (flow/dispatch :app.root.state/close-modal))

;; ---------------------------------------------------------------------------
;; Pieces. Original: lSf (the divider), GSf (a row's round icon), HSf (its
;; avatar), FSf (a count), NSf (an item chip), $W.ISf (the access words).

(defn- divider [& [class]]
  [:div {:class (cx (css :height "1px" :background-color "oklch(60% .0289 248/.15)") class)}])

(defn- round-icon [icon-name]
  [:span {:class (css :width "30px" :height "30px" :background-color (v :bg-accent-gray-alt-elevated) :border-radius "100%"
                      :display :flex :align-items :center :justify-content :center :margin-right "12px" "us-a773fba5")}
   [icon {:icon icon-name :class (css :color (v :fg-base-elevated))}]])

(defn- row-avatar [av]
  [:span {:class (css :margin-right "12px" :width "30px" :height "30px" "us-c6c3cbb2 us-a773fba5")}
   [avatar {:avatar av :size 30}]])

(defn- count-badge
  "How many people a row stands for: opens the workspace's people."
  [n]
  (when (and n (pos? n))
    [:button {:type :button :data-wc :share-count
              :on-click (fn [] (close!) (flow/dispatch :workspace.settings.state/open-settings :members))
              :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "12px" :font-weight 500 :line-height 1.4 "us-c4081d0a")
                         (css :display :inline-block :background-color (v :bg-accent-gray-alt-elevated))
                         [(css "&:hover" {:background-color (v :bg-strong-elevated)})]
                         [(css "&:focus" {:box-shadow "0 0 0 1px var(--border-focus-elevated)"})]
                         (css :color (v :fg-base-elevated) :height "20px" :line-height "14px" :margin-left "8px" :padding-top "3px"
                              :padding-inline "4px" :padding-bottom "4px" :min-width "20px" :text-align :center :border-radius "3px"
                              :position :relative :top "-1px" :outline-style :none))}
     n]))

(defn- item-chip
  "A folder's icon and name, opening it. Original: NSf."
  [item & [{:keys [class icon-size]}]]
  [link {:route (<sub :items.url/labeled-route item) :on-click close! :data-wc :share-inherited-chip
         :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0")
                    (css :display :inline-flex :align-items :center :padding-block "3px" :padding-inline "8px" :cursor :pointer
                         :color (v :fg-base-elevated) :border-radius "2px" :overflow :hidden :background-color (v :gel-shade-base))
                    [(css "&:hover" {:background-color (v :gel-shade-strong)})]
                    class)}
   [:span {:class (css :display :inline-block :margin-right "4px" :vertical-align :bottom)}
    ;; Its own icon, or a folder's outline.
    (if-let [own (meta/icon-name item)]
      [meta/icon-frame {:icon-name own :color (meta/icon-color item) :elevated? true :size (or icon-size 16) :padding 0}]
      [icon {:icon (if (= :multipage (:item-type item)) :folder-outline-tabbed-20 :folder-outline-20)
             :width (or icon-size 16) :height (or icon-size 16)}])]
   [:span {:class (css :overflow :hidden :text-overflow :ellipsis :white-space :nowrap "us-dae0b73e us-7abbff65 us-bc32e561")}
    (meta/display-label item)]])

(defn- access-label
  "Original: $W.ISf (\"has\" for one, \"have\" for many)."
  [access singular?]
  (case access
    ("disabled" "none" :disabled) (if singular? "has no access" "have no access")
    ("view" "viewer" :view) "can view"
    ("comment" "commenter" :comment) "can comment"
    ("readwrite" "editor" "edit" :readwrite) "can edit"
    (str access)))

(def ^:private field-class
  "The share menu's selects. Original: tMg."
  (cx (css :background-color (v :bg-button-secondary-alt-elevated) :color (v :fg-subtle-elevated) :box-shadow :none)
      [(css "&:hover" {:background-color (v :bg-button-secondary-alt-hover-elevated)})]))

(def ^:private label-class
  (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 400 :line-height 1 "us-36903da7")
      (css :line-height "20px")))

(def ^:private hint-class
  "Original: vTf's words."
  (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1.4 "us-f3b60761")
      (css :color (v :fg-subtler-elevated) :margin-top "10px")))

(defn- access-row
  "One row of the permissions: an icon or avatar, the label (with \"(you)\"),
  a description, and the access: \"owner\", or a select. Original: HTf."
  [{:keys [icon-name av label owner? you? description access options on-change changeable? singular? aria-label data-wc]
    :or {singular? true}}]
  [:div {:class (css :display :flex :align-items :center :padding "15px") :data-wc :share-access-row}
   (cond icon-name [:div {:class (when description (css :align-self :flex-start))} [round-icon icon-name]]
         av [row-avatar av])
   [:div {:class (css :display :flex :flex-direction :column)}
    [:div {:class label-class}
     label
     (when you? [:span {:class (css :margin-left "8px" :opacity ".5")} "(you)"])]
    description]
   (if owner?
     [:div {:class (css :margin-left :auto)} "owner"]
     [select/select {:value access :aria (cond-> {:aria-label aria-label} data-wc (assoc :data-wc data-wc))
                     :class (cx (css :margin-left :auto) (when description (css :align-self :flex-start :margin-top "-5px")))
                     :field-class field-class
                     :disabled? (not changeable?)
                     :options (for [{v :access :keys [disabled?]} options]
                                {:value v :disabled? disabled? :label (access-label v singular?)})
                     :on-change on-change}])])

;; ---------------------------------------------------------------------------
;; Copy link, with the board's link options. Original: eUf (bUf copies and
;; says "Link copied" for a second), the link-extra-options* of a board (THg,
;; UHg over SHg) and enrich-url (UIg: the view or presentation after an @).

(defonce ^:private copied? (r/atom false))
(defonce ^:private include-pos? (r/atom false))
(defonce ^:private presentation? (r/atom false))

(defn- write-clipboard! [text]
  (or (some-> js/navigator .-clipboard (.writeText text) (.catch (fn [_] nil)))
      (let [ta (js/document.createElement "textarea")]
        (set! (.-value ta) text)
        (.appendChild js/document.body ta)
        (.select ta)
        (js/document.execCommand "copy")
        (.remove ta))))

(defn- copy! [url]
  (when url
    (write-clipboard! url)
    (reset! copied? true)
    (js/setTimeout #(reset! copied? false) 1000)))

(defn- share-url
  "What Copy link copies: the item's address, and for a board the view or
  presentation the options ask for."
  [item-id]
  (let [item (<sub :items.state/item item-id)
        url (when item (<sub :items.url/labeled-url item))
        vk (<sub :board.viewport.main.state/selected-file-viewport-key)
        view (when (and vk (= item-id (:file-id vk))) (<sub :board.viewport.state/visible-canvas-rect vk))
        o (when (embed/embeddable? item)
            (opts/encode {:vw (when (and @include-pos? (not @presentation?) view) (select-keys view [:x :y :width :height]))
                          :presentation? @presentation?}))]
    (when url (str url (when o (str "@" o))))))

(defn- copy-link-button [url]
  [button/styled-button {:variant :primary :tint :green :size :s :data-wc :share-copy-link
                         :class (css :width "100%")
                         :data-link url
                         :on-click (fn [^js e] (.stopPropagation e) (copy! url))}
   [button/button-icon (if @copied? :check-2-20 :link-20)]
   [button/centered (if @copied? "Link copied" "Copy link")]])

(defn- link-option
  "A switch the whole row toggles, copying the link again after it.
  Original: SHg."
  [{:keys [on? disabled? set-on title data-wc copy-link]}]
  [:div {:class (cx (css :display :flex :align-items :center) (when-not disabled? (css :cursor :pointer))
                    (css :margin-top "20px"))
         :on-click (fn [^js e]
                     (.stopPropagation e)
                     (when-not disabled?
                       (set-on (not on?))
                       (js/setTimeout copy-link 200)))}
   [:div {:class (css :font-size "15px" :flex-grow 1)} title]
   [export-views/switch {:checked? (boolean on?) :disabled? (boolean disabled?) :label title :data-wc data-wc}]])

(defn- link-options
  "A board's: Include board position, and Open in presentation mode when it
  has frames to present. Each turns the other off."
  [item-id copy-link]
  (let [vk (<sub :board.viewport.main.state/selected-file-viewport-key)
        board-vk (when (and vk (= item-id (:file-id vk))) vk)]
    [:<>
     [link-option {:on? @include-pos? :disabled? @presentation? :set-on #(reset! include-pos? %)
                   :title "Include board position" :data-wc :share-include-position :copy-link copy-link}]
     (when (and board-vk (<sub :board.present.state/can-present? board-vk))
       [link-option {:on? @presentation? :disabled? @include-pos? :set-on #(reset! presentation? %)
                     :title "Open in presentation mode" :data-wc :share-presentation :copy-link copy-link}])]))

;; ---------------------------------------------------------------------------
;; Permissions

(defn- parent-folder
  "The folder an item is in, which its permissions come from. Original: RTf
  shows it for a board's or folder's parent."
  [item]
  (let [parent (<sub :items.state/item (:parent-id item))]
    (when (and parent (or (model/folder-like? parent) (= :file (:item-type parent)))) parent)))

(defn- permissions-header
  "\"Permissions\", then where they come from: \"Inherited from\" the folder,
  or Reset once the item has its own. Original: gUf's head, STf (RTf, QTf)."
  [item {:keys [own? can-change?]}]
  [:div {:class (css :display :flex :margin-top "21px" :align-items :center :height "22px") :data-wc :share-permissions-header}
   [:div {:class (cx (css :text-transform :uppercase :letter-spacing "1.2px" :font-family "Dinsical,system-ui,sans-serif"
                          :font-size "15px" :font-weight 700 :line-height 1.2 "us-d0054f8c")
                     (css :margin-right "16px"))}
    "Permissions"]
   (if own?
     (when can-change?
       [:button {:type :button :data-wc :share-reset
                 :on-click #(flow/dispatch ::state/reset-public (:item-id item))
                 :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1 "us-e5736bec")
                            (css :line-height "16px" :margin-left :auto :display :inline-block :padding-block "3px" :padding-inline "10px"
                                 :cursor :pointer :color (v :fg-base-elevated) :background-color (v :bg-button-secondary-alt-elevated))
                            [(css "&:hover" {:background-color (v :bg-button-secondary-alt-hover-elevated)})]
                            (css :border-radius "3px"))}
        "Reset"])
     (when-let [parent (parent-folder item)]
       [:div {:class (css :display :flex :white-space :nowrap :overflow :hidden :align-items :center :margin-left :auto)
              :data-wc :share-inherited}
        [:div {:class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0")}
         "Inherited from "]
        [item-chip parent {:class (css :margin-left "4px")}]]))])

(def ^:private editor-options
  "What a members' setting gives editors (and, in a private section, everyone). Original: MTf's."
  [{:access "none"} {:access "view"} {:access "comment"} {:access "edit"}])

(def ^:private viewer-options
  "What it gives viewers: never more than they have."
  [{:access "none"} {:access "view"}])

(defn- people-rows
  "Who opens the item by being in the workspace, and what they may do with
  it, for the item and what is in it (server member_access.rs). In a member's
  private section (or a private team's): the owner, then \"Workspace
  members\", no access unless opened; elsewhere \"Workspace editors\" and
  \"Workspace viewers\", by their roles unless closed. Original: LTf and MTf."
  [item-id]
  (let [user (<sub :account.state.user/user)
        workspace (<sub :workspace.state.get/active-workspace)
        w (:workspace-id workspace)
        {:keys [kind editors viewers can-change? owner-id]} (<sub ::state/member-access item-id)
        {:keys [members] editor-count :editors} (when w (<sub :workspace.state.members/stats w))
        viewer-count (when (and members editor-count) (- members editor-count))
        owner (when owner-id (or (when (= (str owner-id) (str (:user-id user))) user)
                                 (some #(when (= (str (:user-id %)) (str owner-id)) %)
                                       (vals (<sub :workspace.state.members/members w)))))
        change! (fn [changes] (flow/dispatch ::state/set-member-access item-id changes))]
    (cond
      (nil? kind) nil

      (= "private" kind)
      [:<>
       (when owner
         [:<>
          [access-row {:av (assoc owner :user-id (:user-id owner)) :label (or (not-empty (:name owner)) (:email owner)) :owner? true
                       :you? (= (str owner-id) (str (:user-id user)))}]
          [divider]])
       [access-row {:icon-name :building-20 :label [:span "Workspace members" [count-badge members]]
                    :singular? false :access editors :options editor-options :changeable? can-change?
                    :aria-label "Workspace members" :data-wc :share-workspace-members
                    :on-change #(change! {:editors % :viewers (if (= "none" %) "none" "view")})}]]

      :else
      [:<>
       [access-row {:icon-name :building-20 :label [:span "Workspace editors" [count-badge editor-count]]
                    :access editors :options editor-options :changeable? can-change? :singular? false
                    :aria-label "Workspace editors" :data-wc :share-workspace-editors
                    :on-change #(change! {:editors %})}]
       (when (and viewer-count (pos? viewer-count))
         [:<>
          [divider]
          [access-row {:icon-name :building-20 :label [:span "Workspace viewers" [count-badge viewer-count]]
                       :access viewers :options viewer-options :changeable? can-change? :singular? false
                       :aria-label "Workspace viewers" :data-wc :share-workspace-viewers
                       :on-change #(change! {:viewers %})}]])])))

(def ^:private public-options
  "Original: OTf."
  [{:access "disabled"} {:access "view"} {:access "comment"} {:access "readwrite"}])

(defn- public-row
  "Anyone with a link: who the link opens for without an account. Where the
  workspace turned public links off, it says so and doesn't change.
  Original: PTf."
  [item-id {:keys [access can-change?]} links-allowed?]
  [access-row {:icon-name :globe-abstract-20 :label [:span "Anyone with a link"]
               :access (if links-allowed? access "disabled") :options public-options
               :changeable? (and can-change? links-allowed?)
               :aria-label "Anyone with a link"
               :data-wc (when links-allowed? :share-public-access)
               :description (when-not links-allowed?
                              [:span {:data-wc :share-links-disabled
                                      :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1 "us-e5736bec")
                                                 (css :color (v :fg-subtler-elevated) :margin-top "6px"))}
                               "Public link access is turned off for this workspace."])
               :on-change #(flow/dispatch ::state/set-public-access item-id {:access %})}])

(defn- sub-row
  "A setting under Anyone with a link: a divider, a round icon, the words
  and a switch. Original: ATf's and DTf's rows."
  [icon-name title control & more]
  (into [:div {:class (css :padding-inline "15px" :padding-bottom "20px")}
         [divider (css :margin-bottom "20px")]
         [:div {:class (css :display :flex :align-items :center)}
          [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 400 :line-height 1 "us-36903da7")
                            (css :line-height "20px" :display :flex :align-items :center :flex-grow 1))}
           [round-icon icon-name]
           title]
          control]]
        more))

(defn- password-row
  "Require password: on, the link asks for it (8 characters at least; kept
  hashed, so the field sets a new one rather than showing it). One set on a
  folder above says so, with the folder. Original: ATf (uTf, xTf, vTf)."
  [item-id {:keys [password? inherited-from]}]
  (r/with-let [wanted? (r/atom false) editing? (r/atom false) password (r/atom "")]
    (let [inherited (when (and password? inherited-from) (<sub :items.state/item inherited-from))
          on? (or password? @wanted?)
          save! #(when (>= (count @password) 8)
                   (flow/dispatch ::state/set-public-access item-id {:password @password})
                   (reset! password "")
                   (reset! editing? false)
                   (reset! wanted? false))]
      [sub-row :lock-outline-20 "Require password"
       [export-views/switch {:checked? on? :label "Require password" :data-wc :share-require-password
                             :disabled? (boolean inherited)
                             :on-change (fn [on]
                                          (reset! password "")
                                          (reset! editing? false)
                                          (if on
                                            (reset! wanted? true)
                                            (do (reset! wanted? false)
                                                (when password? (flow/dispatch ::state/set-public-access item-id {:password nil})))))}]
       (cond
         inherited
         [:p {:class hint-class :data-wc :share-has-password}
          "This password is inherited from "
          [item-chip inherited {:icon-size 12
                                :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "12px" :font-weight 500 :line-height 1 "us-07b906f9")
                                           (css :padding-block "3px" :padding-inline "6px" :transform "translateY(2px)" :margin-right "2px" "us-d86a72d3"))}]
          ". Change it there."]

         (and on? (or (not password?) @editing?))
         [:<>
          [:div {:class (css :display :flex :align-items :center :gap "8px" :margin-top "10px")}
           [fancy-input {:type :password :size :m :placeholder (if password? "New password" "Password") :aria-label "Link password"
                         :auto-focus? true :value @password :data-wc :share-link-password :auto-complete "new-password"
                         :container-style {:flex 1 :min-width 0}
                         :on-change #(reset! password (.. % -target -value))
                         :on-key-down #(case (.-key %)
                                         "Enter" (save!)
                                         "Escape" (when @editing? (.stopPropagation %) (reset! editing? false))
                                         nil)}]
           [button/styled-button {:variant :secondary :size :s :data-wc :share-save-password
                                  :disabled? (< (count @password) 8) :on-click save!}
            "Set password"]]
          [:p {:class hint-class}
           "At least 8 characters. This password will be required to access any nested files and folders."]]

         password?
         [:p {:class hint-class :data-wc :share-has-password}
          "Anyone opening the link enters the password. "
          [:button {:type :button :data-wc :share-set-password :on-click #(reset! editing? true)
                    :class (cx (css :color (v :fg-subtler-elevated)) [(css "&:hover" {:color (v :fg-subtle-elevated)})]
                               (css :text-decoration-line :underline))}
           "Change password"]])])))

(defn- anonymous-row
  "Allow anonymous comments (and edits): what people without an account may
  do. Original: DTf."
  [item-id {:keys [access allow-visitor-updates can-change?]}]
  [sub-row :avatar-outline-20 [:<> "Allow anonymous comments" (when (= "readwrite" access) " and edits")]
   [export-views/switch {:checked? (boolean allow-visitor-updates) :disabled? (not can-change?)
                         :label "Allow anonymous comments" :data-wc :share-allow-anonymous
                         :on-change #(flow/dispatch ::state/set-public-access item-id {:allow-visitor-updates %})}]])

(defn- permissions
  "Original: gUf."
  [item]
  (let [item-id (:item-id item)
        {:keys [access can-change?] :as public} (<sub ::state/public item-id)
        links-allowed? (<sub ::state/links-allowed?)
        on? (and links-allowed? (not= "disabled" access))]
    [:<>
     [permissions-header item {:own? (or (:own? public) (:own? (<sub ::state/member-access item-id)))
                               :can-change? (or can-change? (:can-change? (<sub ::state/member-access item-id)))}]
     [:div {:data-wc :share-permissions
            :class (css :background-color (v :bg-inset-elevated) :border-radius "4px" :margin-top "10px")}
      [people-rows item-id]
      (when public
        [:<>
         [divider]
         [public-row item-id public links-allowed?]
         (when (and on? can-change?) [password-row item-id public])
         (when (and on? can-change? (#{"comment" "readwrite"} access)) [anonymous-row item-id public])])]]))

;; ---------------------------------------------------------------------------
;; Invite: a role and a name or email, with the workspace's members and teams
;; that match. Original: fTf, aTf, ZSf (RSf, SSf, VSf, QSf, PSf).

(def ^:private invite-roles
  "Original: cTf."
  [{:value "viewer" :label "viewer"} {:value "commenter" :label "commenter"} {:value "editor" :label "editor"}])

(def ^:private word-separators #"[\s@.\-_+]+")

(defn- candidates
  "The workspace's members and teams matching `text` (each word starting a
  word of their name or email), up to 20, then the email typed when it is
  none of theirs. Those it is shared with already say so."
  [text members teams shares]
  (when-not (str/blank? text)
    (let [q (str/lower-case (str/trim text))
          words (remove empty? (str/split q word-separators))
          match? (fn [& fields]
                   (let [ws (mapcat #(remove empty? (str/split (str/lower-case (or % "")) word-separators)) fields)]
                     (every? (fn [w] (some #(str/starts-with? % w) ws)) words)))
          shared-emails (set (keep #(some-> (:email %) str/lower-case) shares))
          shared-teams (set (keep #(when (= "team" (:kind %)) (str (:grantee-id %))) shares))
          people (for [m members :when (match? (:name m) (:email m))]
                   {:kind :person :email (:email m) :name (:name m) :user-id (:user-id m) :photo-url (:photo-url m)
                    :already? (contains? shared-emails (some-> (:email m) str/lower-case))})
          team-rows (for [t teams :when (match? (:name t))]
                      {:kind :team :team-id (str (:team-id t)) :name (str (:name t) " team")
                       :already? (contains? shared-teams (str (:team-id t)))})
          found (take 20 (concat people team-rows))
          email? (re-matches #"[^\s@]+@[^\s@]+\.[^\s@]+" q)]
      (vec (if (and email? (not-any? #(= q (some-> (:email %) str/lower-case)) found))
             (cons {:kind :email :email (str/trim text) :already? (contains? shared-emails q)} found)
             found)))))

(defn- candidate-row
  "Original: QSf with RSf (or SSf for an email typed)."
  [{:keys [kind name email already?] :as c} idx selected? on-pick on-hover]
  [:div {:role :option :aria-selected selected? :data-wc :share-candidate
         :class (cx (css :display :flex :align-items :center :padding-block "10px" :padding-inline "15px" :height "60px")
                    (when (pos? idx) (css :border-top-color (v :border-subtle) :border-top-width "1px" :border-top-style :solid))
                    (if already? (css :cursor :default) (css :cursor :pointer))
                    (when selected? (css :background-color (v :bg-button-primary-alt))))
         :on-mouse-over on-hover
         :on-mouse-down #(.preventDefault %)
         :on-click #(when-not already? (on-pick c))}
   (if (= :team kind)
     [:span {:class (css :width "30px" :height "30px" :background-color (v :bg-accent-gray-alt-elevated) :border-radius "100%"
                         :display :flex :align-items :center :justify-content :center "us-a773fba5")}
      [icon {:icon :people-outlined-20}]]
     [avatar {:avatar {:user-id (:user-id c) :name (or name email) :photo-url (:photo-url c)} :size 30}])
   [:div {:class (css :flex-grow 1 :margin-left "10px" :overflow :hidden)}
    [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 500 :line-height 1 "us-4dbaa50b")
                      (if selected? (css :color (v :fg-on-color)) (css :color (v :fg-base)))
                      (css :line-height "20px" :overflow :hidden :text-overflow :ellipsis :white-space :nowrap "us-dae0b73e us-7abbff65 us-bc32e561"))}
     (or (not-empty name) email)]
    (when (and email (not-empty name))
      [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1 "us-e5736bec")
                        (if selected? (css :color (v :fg-on-color)) (css :color (v :fg-subtler)))
                        (css :line-height "17px" :overflow :hidden :text-overflow :ellipsis :white-space :nowrap "us-dae0b73e us-7abbff65 us-bc32e561"))}
       email])]
   (if already?
     [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "12px" :font-weight 400 :line-height 1.4 "us-b6b21f3f")
                       (css :font-size "13px") (if selected? (css :color (v :fg-on-color)) (css :color (v :fg-subtler)))
                       (css :line-height "24px" :flex-shrink 0 :margin-left "10px"))}
      "Already shared"]
     [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "12px" :font-weight 400 :line-height 1.4 "us-b6b21f3f")
                       (css :font-size "13px" :height "24px" :width "60px" :line-height "24px" :text-align :center :border-radius "1px")
                       (if selected?
                         (css :border-color (v :gel-tint-base) :border-width "1px" :border-style :solid)
                         (css :border-color (v :border-base) :border-width "1px" :border-style :solid))
                       (if selected? (css :color (v :fg-on-color)) (css :color (v :fg-accent-blue)))
                       (css :flex-shrink 0 :margin-left "10px"))}
      "Invite"])])

(def ^:private popover-class
  "Original: USf."
  (css :background-color (v :bg-menu) :border-color (v :border-base) :border-width "1px" :border-style :solid :color (v :fg-base)
       :box-shadow (v :shadow-subtle) :border-radius "3px" :overflow-x :hidden :overflow-y :auto :width "380px"))

(defonce ^:private ^{:doc "The invite dialog: {:item-id :role :invites [candidate …]}, or nil. Original: invite-modal-open?."}
  inviting (r/atom nil))

(defn- invite-row [item-id]
  (r/with-let [text (r/atom "") role (r/atom "editor") focused? (r/atom false) selected (r/atom 0) anchor (atom nil)]
    (let [w (<sub :workspace.state.get/active-workspace-id)
          members (vals (<sub :workspace.state.members/members w))
          teams (vals (<sub :team.state.workspace-teams/active-workspace-teams))
          shares (<sub ::state/shares item-id)
          found (candidates @text members teams shares)
          idx (min @selected (max 0 (dec (count found))))
          ;; The one picked goes to the invite dialog (its message, then Send).
          pick! (fn [{:keys [already?] :as c}]
                  (when-not already?
                    (reset! inviting {:item-id item-id :role @role :invites [c]})
                    (reset! text "")
                    (reset! selected 0)))]
      [:div {:class (css :display :flex :align-items :center :margin-top "20px" :position :relative)}
       [:div {:class (css :flex-shrink 0 :line-height 1)} "Invite"]
       [select/select {:value @role :options invite-roles :aria {:aria-label "Invite as" :data-wc :share-invite-role}
                       :on-change #(reset! role %)
                       :field-class (cx field-class (css :color (v :fg-base-elevated)))
                       :class (css :margin-right "5px" :margin-left "10px" :line-height 1 :z-index 2)}]
       [:div {:ref #(reset! anchor %) :class (css :flex-grow 1 :min-width 0 :margin-left "5px")}
        [fancy-input {:placeholder "name or email" :variant :inset :size :m :data-wc "guest-lookup"
                      :aria-label "Invite by name or email" :spell-check false :value @text
                      :on-focus #(reset! focused? true) :on-blur #(reset! focused? false)
                      :on-change #(do (reset! text (.. % -target -value)) (reset! selected 0))
                      :on-key-down (fn [^js e]
                                     (case (.-key e)
                                       "Escape" (when-not (str/blank? @text) (.stopPropagation e) (reset! text ""))
                                       "Enter" (do (.preventDefault e) (some-> (get found idx) pick!))
                                       "ArrowUp" (do (.preventDefault e) (reset! selected (max 0 (dec idx))))
                                       "ArrowDown" (do (.preventDefault e) (reset! selected (min (dec (count found)) (inc idx))))
                                       nil))}]]
       (when (and @focused? (not (str/blank? @text)) (nil? @inviting))
         [fixed-menu/fixed-menu {:el- anchor :align {:x-align :right :y-distance 10} :shrink-to-viewport? true}
          (if (seq found)
            (into [:div {:class popover-class :role :listbox :data-wc "candidates-popover" :on-mouse-down #(.preventDefault %)}]
                  (for [[i c] (map-indexed vector found)]
                    ^{:key (str (name (:kind c)) (or (:user-id c) (:team-id c) (:email c)))}
                    [candidate-row c i (= i idx) pick! #(reset! selected i)]))
            [:div {:class (cx popover-class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 400 :line-height 1 "us-36903da7")
                              (css :padding "10px" :line-height "20px"))
                   :data-wc "candidates-none"}
             [:div "Sorry, there are no matching workspace members."]
             [:div {:class (css :margin-top "10px")}
              "You can also enter an email to invite someone who is not part of the workspace."]])])])))

;; ---------------------------------------------------------------------------
;; The invite dialog: who (more can be added), their role, a message, and
;; Send. Original: Hzi (Dzi, zzi, Czi, the 250-character message).

(def ^:private max-message 250)

(defn- invite-dialog [{:keys [item-id]}]
  (r/with-let [text (r/atom "") message (r/atom "")]
    (let [{:keys [role invites]} @inviting
          item (<sub :items.state/item item-id)
          w (<sub :workspace.state.get/active-workspace-id)
          members (vals (<sub :workspace.state.members/members w))
          teams (vals (<sub :team.state.workspace-teams/active-workspace-teams))
          shares (<sub ::state/shares item-id)
          taken (set (map #(or (:user-id %) (:team-id %) (:email %)) invites))
          found (remove #(contains? taken (or (:user-id %) (:team-id %) (:email %))) (candidates @text members teams shares))
          close (fn [] (reset! inviting nil))
          add! (fn [] (when-let [c (first (remove :already? found))]
                        (swap! inviting update :invites conj c)
                        (reset! text "")))
          send! (fn []
                  (when (and (seq invites) (<= (count @message) max-message))
                    (doseq [{:keys [kind email team-id]} invites]
                      (if (= :team kind)
                        (flow/dispatch ::state/share-with-team item-id team-id role (str/trim @message))
                        (flow/dispatch ::state/share-with-person item-id email role (str/trim @message))))
                    (close)))
          too-long? (> (count @message) max-message)
          label-class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 500 :line-height 1 "us-9b995e01")
                          (css :color (v :fg-subtle)))
          box {:background-color "var(--us-bg-input-rest-67872a41)" :box-shadow "inset 0 0 0 1px var(--us-border-base-1a2a8605)"
               :border-radius "3px" :padding "8px 16px" :width "100%" :box-sizing :border-box :color :inherit :font "inherit"}]
      [l/prompt {:on-close close :labelledby "invite-dialog-title" :data-wc :invite-dialog
                 :class (css :padding-block "40px")}
       [:h1 {:id "invite-dialog-title"
             :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "24px" :font-weight 700 :line-height 1.2 "us-d056ff45")
                        (css :color (v :fg-base) :margin-inline "40px" :margin-bottom "16px" :text-align :center))}
        "Invite people to " (when item (meta/display-label item))]
       [:div {:style {:margin "24px 40px 0"}}
        [:div {:class label-class :style {:margin-bottom "8px"}} "Email"]
        (into [:div {:data-wc :invite-list :style {:display :flex :flex-direction :column :gap "8px" :margin-bottom "10px"}}]
              (for [{:keys [kind name email] :as c} invites]
                ^{:key (str (or (:user-id c) (:team-id c) email))}
                [:div {:data-wc :invite-entry :style (merge box {:display :flex :align-items :center :gap "8px"})}
                 [:span {:style {:flex 1 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap}}
                  (if (= :team kind) name (or (not-empty name) email))
                  (when (and (not= :team kind) (not-empty name)) [:span {:style {:opacity 0.6}} (str "  " email)])]
                 (when (> (count invites) 1)
                   [button/styled-button {:variant :borderless :size :tiny :aria {:label (str "Remove " (or name email))}
                                          :on-click #(swap! inviting update :invites (fn [xs] (vec (remove #{c} xs))))}
                    [button/button-icon :close-16]])]))
        [:input {:type :text :placeholder "Name or email…" :aria-label "Add someone" :data-wc :invite-more :value @text
                 :spell-check false :style box
                 :on-change #(reset! text (.. % -target -value))
                 :on-key-down #(when (= "Enter" (.-key %)) (.preventDefault %) (add!))}]
        (when (and (not (str/blank? @text)) (seq found))
          [:div {:style {:font-size "13px" :opacity 0.7 :margin-top "4px"}}
           (str "Enter adds " (let [{:keys [name email]} (first found)] (or (not-empty name) email)))])
        [:div {:style {:display :flex :align-items :center :gap "8px" :margin-top "16px"}}
         [:span {:class label-class} "As"]
         [select/select {:value role :options invite-roles :aria {:aria-label "Invite as" :data-wc :invite-dialog-role}
                         :on-change #(swap! inviting assoc :role %)}]]
        [:div {:style {:display :flex :flex-direction :column :position :relative :margin-top "22px"}}
         [:label {:for "invite-message" :class label-class :style {:margin-bottom "8px"}} "Add message (optional)"]
         [:textarea {:id "invite-message" :placeholder "Text" :data-wc :invite-message :value @message
                     :style (merge box {:height "100px" :resize :none} (when too-long? {:box-shadow "inset 0 0 0 1px var(--us-fg-accent-danger-b6a01cf0)"}))
                     :on-change #(reset! message (.. % -target -value))
                     :on-key-down #(when (and (= "Enter" (.-key %)) (or (.-metaKey %) (.-ctrlKey %))) (.preventDefault %) (send!))}]
         [:div {:data-wc :invite-message-count
                :style {:align-self :flex-end :font-size "15px" :margin-top "4px" :opacity (if (pos? (count @message)) 1 0)
                        :color (if too-long? "var(--us-fg-accent-danger-b6a01cf0)" "inherit")}}
          (str (count @message) "/" max-message)]]
        [:div {:style {:display :flex :margin-top "16px"}}
         [button/styled-button {:variant :primary :tint :purple :size :s :data-wc :invite-send :style {:flex-grow 1}
                                :disabled? (or (empty? invites) too-long?) :on-click send!}
          (if (> (count invites) 1) "Send invitations" "Send invitation")]]]])))

;; ---------------------------------------------------------------------------
;; The people and teams it is shared with. Original: nTf with kTf.

(def ^:private share-options
  "Original: DWm."
  [{:value "viewer" :label "can view"} {:value "commenter" :label "can comment"} {:value "editor" :label "can edit"}
   {:value :divider} {:value :remove :label "Remove" :danger? true}])

(defn- share-row [item-id idx {:keys [share-id kind email name team-name role grantee-id] :as s} & [read-only?]]
  (let [team? (= "team" kind)
        title (if team? (str team-name " team") (or (not-empty name) email))]
    [:div {:data-wc :share-row
           :class (cx (css :display :flex :align-items :center :justify-content :space-between :height "60px" :padding-inline "15px")
                      (when (pos? idx) (css :border-top-color (v :bg-menu-elevated) :border-top-width "1px" :border-top-style :solid)))}
     [:div {:class (css :display :flex :min-width 0 :flex-grow 0 :flex-shrink 1 :flex-basis :auto :align-items :center)}
      (if team?
        [round-icon :people-outlined-20]
        [avatar {:avatar {:user-id grantee-id :name title} :size 30}])
      [:div {:class (css :margin-left "13px" :flex-grow 1 :overflow :hidden :cursor :auto :user-select :text)}
       [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0")
                         (css :line-height "18px") (css :overflow :hidden :text-overflow :ellipsis :white-space :nowrap "us-dae0b73e us-7abbff65 us-bc32e561"))}
        title]
       (when (and (not team?) (not-empty name))
         [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "12px" :font-weight 400 :line-height 1.4 "us-b6b21f3f")
                           (css :font-size "13px" :line-height "16px" :opacity ".8")
                           (css :overflow :hidden :text-overflow :ellipsis :white-space :nowrap "us-dae0b73e us-7abbff65 us-bc32e561"))}
          email])]]
     [select/select {:value role :options share-options :field-class field-class :disabled? read-only?
                     :aria {:aria-label (str title "'s access") :data-wc :share-role}
                     :class (css :margin-top "3px" :margin-left "10px" :flex-shrink 0)
                     :on-change #(if (= :remove %)
                                   (flow/dispatch ::state/unshare item-id share-id)
                                   (flow/dispatch ::state/change-share item-id s %))}]]))

(defn- shares-list [item-id]
  (let [shares (<sub ::state/shares item-id)]
    (when (seq shares)
      (into [:div {:data-wc :share-list
                   :class (css :border-radius "3px" :background-color (v :bg-inset-elevated) :margin-top "20px")}]
            (for [[i s] (map-indexed vector shares)]
              ^{:key (:share-id s)} [share-row item-id i s])))))

(defn- inherited-shares
  "The shares of the folders the item is in: they apply to it too, and change
  there. A box of its own, its head \"Inherited from\" the folder. Original: pTf."
  [item]
  (let [shares (<sub ::state/inherited-shares (:item-id item))
        parent (parent-folder item)]
    (when (seq shares)
      (into [:div {:data-wc :share-inherited-list
                   :class (css :border-radius "3px" :background-color (v :bg-inset-elevated) :margin-top "20px")}
             (when parent
               [:div {:class (css :height "40px" :padding-inline "16px" :display :flex :align-items :center
                                  :border-bottom-color (v :bg-menu-elevated) :border-bottom-width "1px" :border-bottom-style :solid)}
                [:div {:class (css :display :flex :white-space :nowrap :overflow :hidden :align-items :center)}
                 [:div {:class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0")}
                  "Inherited from "]
                 [item-chip parent {:class (css :margin-left "4px")}]]])]
            (for [[i s] (map-indexed vector shares)]
              ^{:key (:share-id s)} [share-row (:item-id item) i s true])))))

;; ---------------------------------------------------------------------------
;; Access requests. Original: $Tf with YTf.

(defn- access-requests [item-id]
  (let [requests (<sub ::state/access-requests item-id)]
    (when (seq requests)
      [:div {:class (css :margin-top "21px")}
       [:div {:class (css :text-transform :uppercase :letter-spacing "1.2px" :font-family "Dinsical,system-ui,sans-serif"
                          :font-size "15px" :font-weight 700 :line-height 1.2 "us-d0054f8c")}
        "Access requests"]
       (into [:div {:data-wc :access-requests
                    :class (css :border-radius "3px" :background-color (v :bg-inset-elevated) :margin-top "12px")}]
             (for [[i {:keys [request-id name email message]}] (map-indexed vector requests)]
               ^{:key request-id}
               [:div {:style {:min-height "60px"}
                      :class (cx (css :display :flex :align-items :center :padding-inline "15px" :justify-content :space-between)
                                 (when (pos? i) (css :border-top-color (v :bg-menu-elevated) :border-top-width "1px" :border-top-style :solid)))}
                [:div {:class (css :display :flex :min-width 0 :flex-grow 0 :flex-shrink 1 :flex-basis :auto :align-items :center)}
                 [avatar {:avatar {:name (or (not-empty name) email)} :size 30}]
                 [:div {:class (css :margin-left "13px" :flex-grow 1 :overflow :hidden :cursor :auto :user-select :text)}
                  [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0")
                                    (css :line-height "18px"))}
                   (str (or (not-empty name) email) " wants access")]
                  (when (seq message)
                    [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "12px" :font-weight 400 :line-height 1.4 "us-b6b21f3f")
                                      (css :font-size "13px" :line-height "16px" :opacity ".8"))}
                     message])]]
                [:div {:class (css :display :flex :align-items :center :gap "4px")}
                 [button/styled-button {:variant :secondary :size :s :aria {:label (str "Allow " email " to view")}
                                        :on-click #(flow/dispatch ::state/resolve-access-request item-id request-id true "viewer")}
                  "Can view"]
                 [button/styled-button {:variant :secondary :size :s :aria {:label (str "Allow " email " to edit")}
                                        :on-click #(flow/dispatch ::state/resolve-access-request item-id request-id true "editor")}
                  "Can edit"]
                 [button/styled-button {:variant :flat :size :s :aria {:label (str "Deny " email)}
                                        :on-click #(flow/dispatch ::state/resolve-access-request item-id request-id false nil)}
                  "Deny"]]]))])))

;; ---------------------------------------------------------------------------
;; The menu

(defn- share-tab
  "Original: lUf (eUf, the link options, hUf)."
  [item]
  (let [item-id (:item-id item)
        url (share-url item-id)
        copy-link #(copy! (share-url item-id))]
    [:div {:class (css :display :flex :flex-direction :column)}
     [copy-link-button url]
     (when (embed/embeddable? item) [link-options item-id copy-link])
     [divider (css :margin-top "20px")]
     [permissions item]
     [invite-row item-id]
     [shares-list item-id]
     [inherited-shares item]
     [access-requests item-id]]))

(defn- share-dialog
  "The share menu on its Share or Embed tab: the same card and tabs as its
  Export tab (items.export.views), under the titlebar's buttons; a click
  outside it or Escape closes it. Original: Vfi with Tfi and Pfi."
  [{:keys [item-id initial-tab]}]
  (let [item (<sub :items.state/item item-id)
        error (<sub ::state/error)
        embed? (and item (embed/embeddable? item))
        tab (if (and embed? (= :embed initial-tab)) :embed :share)]
    [:<>
     ;; The modal layer covers the window: a press on it, outside the menu, closes the menu.
     [:div {:class (css :position :absolute :inset 0) :on-mouse-down close!}]
     [kb/bindings {"esc" (fn [] (close!) true)} :modal? true]
     ;; Over the menu (its card is at 900).
     (when (and @inviting (= item-id (:item-id @inviting)))
       [:div {:style {:position :fixed :inset 0 :z-index 1000}} [invite-dialog {:item-id item-id}]])
     [export-views/menu-card {:role :dialog :data-wc :share-dialog
                              :aria-label (str "Share " (if item (model/item-label item) "this"))}
      [export-views/tab-bar {:active tab :item-id item-id :share? true :embed? embed?}]
      [:div {:class (css :display :flex :flex-direction :column :padding "20px")}
       (cond
         (= :embed tab) [embed/embed-tab item-id]
         item [share-tab item])
       (when error [:div {:role :alert :data-wc :share-error :class (css :color (v :fg-accent-danger) :margin-top "10px")} error])]]]))

(defmethod root-views/modal-view* state/modal-id [_ args] [share-dialog args])

;; ---------------------------------------------------------------------------
;; The titlebar's Share button

(defn- share-loader
  "Reads what the Share button's tooltip says (the item's shares, the requests
  waiting, the workspace's link access) when an item opens."
  [item-id]
  (r/with-let [_ (do (flow/dispatch ::state/load-shares item-id)
                     (flow/dispatch ::state/load-public item-id)
                     (flow/dispatch ::state/load-member-access item-id)
                     (flow/dispatch ::state/load-access-requests item-id)
                     (flow/dispatch ::state/load-link-access))]
    nil))

(defn share-button
  "Opens the Share dialog of `item`, for those who can change the item. In
  server mode; in the local editions (outside parity runs) it says sharing
  needs a server and offers one (local.sync-views). Original: ogi / the
  share menu button."
  [{:keys [item]}]
  (let [server? (app.api/server-mode?)
        requests (when server? (seq (<sub ::state/access-requests (:item-id item))))]
    ;; An anonymous visitor shares nothing (they may edit a board a link lets them edit).
    (when (and (or server? (sync-views/enabled?)) (<sub :items.state.access/can-write-content? (:item-id item))
               (not (:visitor? (<sub :account.state.user/user))))
      [:<>
       (when server? ^{:key (str (:item-id item))} [share-loader (:item-id item)])
       ;; Original: lgi, the Embed… command beside the share menu (boards only, with a server).
       (when (and server? (embed/embeddable? item))
         [registry/command {:id :embed-item :title "Embed…" :icon :embed-outline-20 :category :file
                            :on-invoke-fn #(flow/dispatch ::state/show-share-menu (:item-id item) {:initial-tab :embed})}])
       ;; The tooltip says who can open it (hgi); a dot means requests for access are waiting (igi).
       [titlebar/group-button {:tooltip (if server? (<sub ::state/permission-summary (:item-id item)) "Share")
                               :tooltip-delay 0 :selected? false :data-wc "share-button"
                               :on-click #(if server?
                                            (flow/dispatch ::state/show-share-menu (:item-id item))
                                            (sync-views/prompt! :share (:item-id item)))}
        ;; Who can open it (hgi): a globe, a lock, or people.
        [icon {:icon (if server? (<sub ::state/permission-icon (:item-id item)) :person-add-outline-20)}]
        "Share"
        (when requests
          [:span {:data-wc :share-requests-dot :aria-label "Requests for access"
                  :style {:width "6px" :height "6px" :border-radius "50%" :background "oklch(61% 0.148288 249)"
                          :margin-left "4px"}}])]])))
