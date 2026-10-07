(ns settings.prefs.views
  "Preferences: the interface color mode, the desktop app, how messages to
  the agent are sent, and the zoom direction. Original: settings.prefs.views
  (P7i with n7i Mode, M7i/q7i Desktop app, N7i/l7i Agent and O7i/e7i Advanced
  settings, main.js:373859-374815). Its Notifications section (email or
  Slack notifications of mentions and replies) and newsletter switches need
  services this server doesn't run, and link handling needs the desktop
  app's protocol handler; they aren't shown."
  (:require [account.state.user]
            [ai.chat.state]
            [color-mode.state]
            [command.cmd.help]
            [common.button :refer [styled-button centered]]
            [common.icon :refer [icon]]
            [common.segmented :refer [segmented]]
            [page.switch :as switch]
            [settings.layout :as l]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private title-class
  (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0")
      (css :color (v :fg-base) :margin-bottom "4px" :margin-top 0)))

(def ^:private description-class
  (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1 "us-e5736bec")
      (css :color (v :fg-subtler) :margin 0)))

(defn- pref-icon
  "Original: Zng."
  [name]
  [:div {:class (css :display :flex :align-items :center :justify-content :center :width "32px" :height "32px" :flex-shrink 0
                     :color (v :fg-subtle))}
   [icon {:icon name}]])

(defn- pref-row [{:keys [icon-name title description data-wc]} control]
  [l/row {:class (css :align-items :center :gap "8px") :data-wc data-wc}
   (when icon-name [pref-icon icon-name])
   [l/text {:class (css :margin-right "40px")}
    [:h3 {:class title-class} title]
    (when description [:p {:class description-class} description])]
   control])

(defn- mode
  "Original: n7i."
  []
  [l/section
   [l/heading {} "Mode"]
   [l/card {}
    [pref-row {:icon-name :theme-alt-20 :title "Interface color mode" :description "Select the mode of the interface"
               :data-wc "pref-color-mode"}
     [segmented {:options (<sub :color-mode.state/color-mode-options) :value (<sub :color-mode.state/color-mode)
                 :variant :secondary :size :xs
                 :on-change #(flow/dispatch :color-mode.state/set-color-mode %)}]]]])

(defn- desktop-app
  "Original: M7i with q7i (on the web: get the desktop app)."
  []
  [l/section
   [l/heading {} "Desktop app"]
   [l/card {}
    [pref-row {:icon-name :download-app-20 :title "Get the desktop app"}
     [styled-button {:size :xs :variant :primary :tint :green
                     :on-click #(flow/dispatch :command.cmd.help/open-download-desktop-app)}
      [centered command.cmd.help/download-title]]]]])

(defn- agent
  "Original: N7i with l7i."
  []
  (let [defmod? (<sub :ai.chat.state/submit-with-defmod-enter?)
        hint (css :color (v :fg-subtler) :margin-left "8px")]
    [l/section
     [l/heading {} "Agent"]
     [l/card {:data-wc "pref-agent"}
      [l/row {:class (css :align-items :center :border-style :none :gap "8px")}
       [pref-icon :flyer-message-outline-20]
       [l/text {} [:h3 {:class title-class} "Send messages to agent with"]]]
      [:div {:role :radiogroup :class (css :padding-bottom "16px" :padding-left "56px" :display :flex :flex-direction :column :gap "8px")}
       (for [[value label note] [[false "Enter" "(Shift + Enter for new line)"]
                                 [true (if (re-find #"Mac" (str js/navigator.platform)) "⌘ Enter" "Ctrl Enter") "(Enter for new line)"]]]
         ^{:key (str value)}
         [:label {:class (css :display :flex :align-items :center :gap "6px" :cursor :pointer)}
          [:input {:type :radio :name "agent-submit" :checked (= value defmod?)
                   :on-change #(flow/dispatch :ai.chat.state/set-submit-with-defmod-enter value)}]
          [:span label] [:span {:class hint} note]])]]]))

(defn- advanced
  "Original: O7i with j7i and e7i."
  []
  (let [on? (boolean (<sub :account.state.user/user-data [:settings :invert-zoom]))]
    [l/section
     [l/heading {} "Advanced settings"]
     [l/card {:id "advanced"}
      [l/row {:class (css :align-items :center) :data-wc "pref-invert-zoom"}
       [l/text {:class (css :margin-right "40px")} [:h3 {:class title-class} "Invert zoom direction"]]
       [:span {:aria-label "Invert zoom direction"}
        [switch/switch {:on? on? :on-click #(flow/dispatch :account.state.user/update-user-data [:settings :invert-zoom] (not on?))}]]]]]))

(defn page
  "The Preferences page. Original: P7i."
  []
  [:div {:data-wc "preferences-settings" :class (cx "preferences-settings" (css :max-width "600px"))}
   [mode]
   [desktop-app]
   (when (<sub :ai.chat.state/available?) [agent])
   [advanced]])
