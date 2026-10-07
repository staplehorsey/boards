(ns navbar.views.workspace
  "The active workspace button at the top of the sidebar and its menu:
  switch workspace, invite people, settings, create a workspace, log out.
  Shown with a server only (the local library has one workspace).
  Original: Gze (the button) and Eze (its popup), main.js:246381-246460."
  (:require [account.state.user]
            [app.api :as api]
            [app.context-menu.state]
            [app.context-menu.views :as context-menu]
            [app.server :as server]
            [board.multiplayer.state :as mp]
            [common.icon :refer [icon]]
            [common.menu :refer [menu-item menu-separator]]
            [common.tooltip :refer [tooltip]]
            [red.dom :as dom]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]
            [workspace.settings.state]
            [workspace.state.get]))

(defn- initial [name] (or (some-> name not-empty (subs 0 1) .toUpperCase) "W"))

(defn workspace-avatar
  "A workspace's avatar, or its initial on a colored square. Original: JX."
  [{:keys [name workspace-id photo-url]} size]
  (if photo-url
    [:img {:src photo-url :alt "" :draggable false :data-wc "workspace-avatar"
           :style {:width size :height size :border-radius "5px" :flex-shrink 0 :object-fit :cover}}]
    [:div {:style {:width size :height size :border-radius "5px" :flex-shrink 0 :display :flex :align-items :center
                   :justify-content :center :font-size (* 0.55 size) :font-weight 600 :color "#fff"
                   :background (mp/user-color workspace-id)}}
     (initial name)]))

(defn- open-settings [tab] (flow/dispatch :workspace.settings.state/open-settings tab))

(defmethod context-menu/context-menu* :navbar/workspace [_]
  (let [active (<sub :workspace.state.get/active-workspace)
        workspaces (<sub :workspace.state.get/workspaces)
        user (<sub :account.state.user/user)]
    (if (:visitor? user)
      ;; An anonymous visitor of a share link: they can sign in (or up). Original: hte.
      [:div {:role :menu :aria-label "Workspaces" :style {:min-width "240px"}}
       [menu-item {:icon :person-20 :title "Anonymous viewer" :disabled? true}]
       [menu-separator]
       [menu-item {:icon :exit-right-20 :title "Log in" :on-click api/go-to-login!}]
       [menu-item {:icon :person-add-outline-20 :title "Sign up" :on-click api/go-to-login!}]]
    [:div {:role :menu :aria-label "Workspaces" :style {:min-width "240px"}}
     (for [{:keys [workspace-id name] :as ws} workspaces]
       ^{:key (str workspace-id)}
       [menu-item {:title [[:div {:style {:display :flex :align-items :center :gap "8px"}}
                            [workspace-avatar ws 20]
                            [:span {:style {:flex 1 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap}} name]
                            (when (= workspace-id (:workspace-id active)) [icon {:icon :check-2-20}])]]
                   :on-click #(when (not= workspace-id (:workspace-id active)) (server/switch-workspace! workspace-id))}])
     [menu-separator]
     (when (:admin active)
       [menu-item {:icon :person-add-outline-20 :title "Invite people..." :on-click #(open-settings :members)}])
     [menu-item {:icon :settings-outline-20 :title "Settings" :on-click #(open-settings :general)}]
     [menu-item {:icon :add-20 :title "Create new workspace" :on-click #(open-settings :create)}]
     [menu-separator]
     [menu-item {:icon :person-20 :title (or (:email user) (:name user)) :disabled? true}]
     (when (:platform-admin user)
       [menu-item {:icon :settings-outline-20 :title "Platform admin" :on-click #(js/location.assign "/admin")}])
     [menu-item {:icon :exit-right-20 :title "Log out" :on-click api/logout!}]])))

(defn workspace-button
  "The active workspace's name; opens the workspace menu. Original: Gze."
  []
  (let [workspace (<sub :workspace.state.get/active-workspace)
        open? (<sub :app.context-menu.state/menu-open? :menu-id :navbar/workspace)]
    [:div {:class (css :user-select :none :display :flex :flex 1 :min-width 0 :position :relative)}
     [tooltip (when-not open? {:tooltip "Active workspace and settings" :alignment :bottom :distance 12})
      [:button {:type :button
                :aria-label "Workspace menu"
                :aria-expanded open? :aria-haspopup :menu
                :class (cx (css :display :flex :align-items :center :height "32px" :border-radius "4px" :cursor :pointer
                                :overflow :hidden)
                           (css :color (v :fg-base-elevated)))
                :style {:padding-inline "6px" :gap "8px" :background (when open? "var(--us-bg-navbar-hover-af98fb47)")
                        :border :none :min-width 0 :max-width "100%" :font-family "inherit" :font-weight 600 :font-size "14px"}
                :on-click (fn [^js e]
                            (context-menu/show! e :navbar/workspace
                                                {:rect (dom/bounding-rect (.-currentTarget e))
                                                 :position :left :vertical-distance 36}))}
       [workspace-avatar workspace 20]
       [:div {:style {:white-space :nowrap :overflow :hidden :text-overflow :ellipsis :min-width 0}} (:name workspace)]
       [icon {:icon :chevron-down-16}]]]]))
