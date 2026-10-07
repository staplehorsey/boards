(ns team.views.content
  "A section page: My boards, or a team's section. Its own header with the
  section name, its actions and search, above the folder content. A team's
  section shows the team's icon (changeable by its admins), the favorites star
  and the sync indicator by its name, whether the team is open or private, the
  members and, for an open team the user isn't in, Join team.
  Original: team.views.content (HRi/IRi, kQi, cQi, $Pi, ZPi, bQi, YPi, WPi,
  hQi, fQi, eQi; main.js:365405-366670)."
  (:require [ai.chat.state]
            [app.api]
            [common.icon :refer [icon]]
            [file.titlebar.views :as file-titlebar]
            [folder.multiselect.views :as multiselect]
            [folder.views.content :as folder]
            [items.model :as model]
            [items.state :as items]
            [items.views.content :as content]
            [items.views.titlebar :as titlebar]
            [red.content-size]
            [team.state.workspace-teams]
            [team.views.home-intro :as home-intro]
            [team.views.icon :as team-icon]
            [workspace.settings.state :as settings]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- team-title
  "A team's name: its icon, the name, the star and the sync indicator.
  Original: ZPi."
  [{:keys [section team]}]
  [:div {:class (css :align-items :center :display :flex :justify-content :center)}
   (if (:admin? team)
     [team-icon/changeable {:team team :section-id (:item-id section)}]
     [team-icon/glyph {:team team :padding 6}])
   [titlebar/crumb {:title (:name team)
                    :container* :h1
                    :class (css :margin-left "2px")}]
   [titlebar/favorite-star {:item section}]
   [titlebar/sync-indicator]])

(defn- title
  "The section name and its actions. Original: ZPi."
  [{:keys [section team] :as props}]
  (if team
    [team-title props]
    [:div {:class (css :align-items :center :display :flex :justify-content :center)}
     [titlebar/crumb {:title (model/item-label section)
                      :container* :h1
                      :class (css :margin-left "6px")
                      :all-caps? true}]
     [titlebar/more {:item section}]]))

(defn- private-badge
  "Says whether a team is private or open. Original: EPi (DPi)."
  [{:keys [private?]}]
  [:span {:data-wc "team-badge"
          :class (cx (css :align-items :center :display :flex :border-radius "4px")
                     (css :font-size "11px" :font-weight 700 :height "20px" :padding-inline "6px" :letter-spacing "0.5px"
                          :text-transform :uppercase :margin-inline "6px")
                     (css :color (v :fg-subtle) :background-color (v :bg-button-secondary-hover)))}
   (when private? [icon {:icon :lock-outline-20 :width 12 :height 12 :class (css :margin-right "4px")}])
   (if private? "Private Team" "Open Team")])

(defn- teams-crumb
  "The \"Teams\" the team's name hangs under. Original: WPi."
  []
  [:<>
   [titlebar/crumb {:title "Teams" :all-caps? true :class (css :padding-inline "6px" :color (v :fg-subtler))}]
   [titlebar/separator {}]])

(defn- left-side
  "Original: $Pi, with the mini layout YPi: the icon, the name and the badge on one line."
  [{:keys [team] :as props}]
  (if (<sub :red.content-size/mini?)
    [:div {:class (css :align-items :center :display :flex :flex-grow 1 :justify-content :flex-start :position :relative)}
     (when team [team-icon/glyph {:team team :padding 6}])
     [:span {:class (css :margin-inline "6px")} (if team (:name team) (model/item-label (:section props)))]
     (when team [private-badge team])]
    [:div {:class (css :align-items :center :display :flex :flex-grow 1 :justify-content :flex-start :position :relative)}
     [:div {:class (css :display :flex :align-items :center)}
      (when team [teams-crumb])
      [title props]]]))

(defn- members-button
  "Who is in the team: opens the members. Original: fQi (GPi with FPi)."
  [{:keys [team-id member-count admin?]}]
  (let [label (if admin? "Manage members" "View members")]
    [titlebar/group-button {:tooltip label :data-wc "team-members"
                            :aria {:label label}
                            :on-click #(do (flow/dispatch :workspace.settings.state/open-settings :teams)
                                           (settings/load-team! team-id))}
     [:span {:class (css :padding-inline "4px")}
      (if (pos? member-count) (str member-count (if (= 1 member-count) " member" " members")) "No members")]]))

(defn- join-button
  "Original: eQi."
  [{:keys [team-id]}]
  [titlebar/group-button {:tooltip "Join team" :data-wc "join-team"
                          :on-click #(flow/dispatch :team.state.workspace-teams/join-team team-id)}
   [:span {:class (css :padding-inline "4px")} "Join team"]])

(defn- leave-button
  "Original: vdj (Leave team)."
  [{:keys [team-id]}]
  [titlebar/group-button {:tooltip "Leave team" :data-wc "leave-team"
                          :on-click #(settings/leave-team! team-id)}
   [:span {:class (css :padding-inline "4px")} "Leave team"]])

(defn- home-button
  "Opens the team's home board or doc. Original: the team's home tab (team.state.home)."
  [team]
  [titlebar/group-button {:tooltip "Team home" :data-wc "team-home"
                          :on-click #(settings/open-team! team)}
   [icon {:icon :home-20 :width 20 :height 20}]
   [:span {:class (css :padding-inline "4px")} "Home"]])

(defn- agent-button
  "Opens the AI agent, where there is one. Original: rdi."
  []
  (when (<sub :ai.chat.state/available?)
    [titlebar/group-button {:tooltip "Open Boards Agent" :shortcut "defmod-." :data-wc "agent-button"
                            :on-click #(flow/dispatch :ai.chat.state/toggle-open)}
     [:span {:class (css :padding-inline "4px")} "Agent"]]))

(defn- right-side
  "Original: bQi: the team's badge and members (not in the mini layout), then
  search and the agent. Jgi, the plan limits, draws the free-trial notice
  (Igi, when a trial has under 7 days left: our plans have no trial) and the
  object-limit chip (Cgi, for boards and folders, never a section); the visitors'
  log in buttons (hte) are for logged-out visitors, and our server logs people
  in before a page opens."
  [{:keys [team]}]
  (let [mini? (<sub :red.content-size/mini?)]
    [:div {:class (css :flex-grow 0 :flex-shrink 0 :display :flex :justify-content :flex-end :align-items :center)}
     (when (and team (not mini?)) [private-badge team])
     (when (and team (not mini?))
       [:<>
        (when (:home-item-id team) [home-button team])
        (when (and (not (:member? team)) (not (:private? team))) [join-button team])
        [members-button team]
        (when (:member? team) [leave-button team])])
     [file-titlebar/search-button]
     [agent-button]]))

(defn- bar
  "Original: cQi."
  [props]
  [titlebar/bar {:style {:box-shadow nil}}
   [left-side props]
   [right-side props]
   [multiselect/banner {:item (:section props)}]])

(defn- header
  "Original: kQi. A section with tabs (jQi) is a hosted feature (shared sections);
  a team's section is a single page."
  [props]
  [:header {:class (css :box-shadow (v :titlebar-shadow) :position :relative :z-index 2)}
   [bar props]])

(defn- section-content
  "Original: HRi."
  [{:keys [section team]}]
  ;; The empty-state image (Jqi) comes from folder.views.grid/folder-items.
  [:div {:class (css :display :flex :flex-direction :column :height "100%" :width "100%")}
   [header {:section section :team team}]
   ;; Original: QPi, the home tab's "Give your team a home".
   [home-intro/intro team]
   [:div {:class (css :flex 1 :position :relative)}
    ;; Original: lQi (the banner's offset below a header without tabs).
    [folder/folder {:section section :multiselect-top (+ 48 74 -30)}]]])

(defn- forbidden
  "A team the user can't open. Original: aT."
  []
  [:div {:data-wc "team-forbidden"
         :style {:padding "48px 24px" :text-align :center :color "var(--us-fg-subtle-ec02c4a4)"}}
   "This team is private. Ask one of its members to add you."])

;; Original: IRi, with the team section wQi: a deleted team says so, a section
;; whose team the user can't open is not found.
(defmethod content/content* :section [section _]
  (let [team (<sub :team.state.workspace-teams/section-team (:item-id section))
        team-section? (some? (get-in section [:data :team-id]))]
    (cond
      (and team-section? (nil? team) (<sub :team.state.workspace-teams/ready?)) [forbidden]
      (<sub ::items/children-loaded? (:item-id section)) [section-content {:section section :team team}]
      :else [:<>])))

;; Original: WBg :section. The page draws its own header.
(defmethod titlebar/titlebar* :section [_] nil)
