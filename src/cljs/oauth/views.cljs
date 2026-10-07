(ns oauth.views
  "The OAuth consent page. Original: oauth.views/oauth (Dwg the scopes, \"What
  will <app> be able to do?\"; Fwg \"You'll be returned to <domain> after you
  allow access.\"; the Cancel and Allow buttons). An MCP app is not limited to
  one workspace, so there is no workspace to pick."
  (:require [app.root.views :as root-views]
            [common.button :refer [styled-button]]
            [oauth.state :as state]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private fg "var(--us-fg-base-3a2db074)")
(def ^:private fg-subtle "var(--us-fg-subtle-ec02c4a4)")
(def ^:private bg "var(--us-bg-base-4315fdef)")
(def ^:private bg-canvas "var(--us-bg-canvas-fb2bc175)")
(def ^:private border "var(--us-border-base-1a2a8605)")
(def ^:private danger "var(--us-fg-accent-danger-b6a01cf0)")

(defn scopes
  "What the app will be able to do, by scope. Original: Dwg (Ivh), the texts
  for an app that isn't limited to one workspace."
  [granted]
  (filter #(contains? granted (first %))
          [["files" "View and create files across your workspaces"]
           ["members" "View workspace members"]]))

(defn- page []
  (let [name (or (<sub ::state/client-name) "The app")
        error (<sub ::state/error)
        loading? (<sub ::state/loading?)
        busy? (or (<sub ::state/approving?) (<sub ::state/denying?))]
    [:div {:style {:position :fixed :inset 0 :display :flex :align-items :center :justify-content :center
                   :background bg-canvas :color fg :font-family "Dinsical,system-ui,sans-serif" :font-size "14px"}}
     [:div {:role :dialog :aria-label "Connect an app" :data-wc :oauth-consent
            :style {:width "min(420px, calc(100vw - 32px))" :background bg :border (str "1px solid " border)
                    :border-radius "12px" :padding "28px" :display :flex :flex-direction :column :gap "16px"}}
      (cond
        error [:div {:role :alert :style {:color danger}} error]
        loading? [:div {:style {:color fg-subtle}} "Loading…"]
        :else
        [:<>
         [:h1 {:style {:margin 0 :font-size "18px" :font-weight 600}} (str name " wants to access your Boards account")]
         [:div {:style {:font-weight 500}} (str "What will " name " be able to do?")]
         [:ul {:style {:margin 0 :padding-left "20px" :display :flex :flex-direction :column :gap "6px"}}
          (for [[k text] (scopes (<sub ::state/granted-scopes))] ^{:key k} [:li text])]
         (when-let [domain (<sub ::state/redirect-domain)]
           [:div {:style {:color fg-subtle :font-size "13px"}}
            "You’ll be returned to " [:b domain] " after you allow access."])
         [:div {:style {:display :flex :justify-content :flex-end :gap "8px"}}
          [styled-button {:variant :secondary :size :m :disabled? busy? :on-click #(flow/dispatch ::state/deny)} "Cancel"]
          [styled-button {:variant :primary :tint :purple :size :m :disabled? busy? :on-click #(flow/dispatch ::state/approve)}
           "Allow"]]])]]))

(defmethod root-views/root-view ::state/page [_ & _] [page])
