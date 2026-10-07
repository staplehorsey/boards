(ns app.views.session-notice
  "The SSO session notice: Session expiring soon (Your SSO session will
  expire in N minutes, Extend session) or Session expired (Your SSO session
  has expired, Renew session). Original: Cme (main.js:237687-237760), with
  the notice icons of /s/images/notice-icons."
  (:require [app.state.actionbar :as actionbar]
            [app.version.state]
            [workspace.state.get]
            [workspace.settings.state]
            [common.button :refer [styled-button centered]]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn update-notice
  "Boards is ready to update: Click to refresh. Original: tde."
  []
  (when (<sub :app.version.state/show-new-version-popup?)
    (let [blocking? (<sub :app.version.state/client-too-old?)]
    [:div {:role :alert :data-wc "update-notice" :data-blocking (when blocking? "true") :on-click #(js/location.reload)
           :style {:position :fixed :right "16px" :bottom "72px" :z-index 1001 :width "320px" :padding "14px"
                   :border-radius "8px" :display :flex :gap "12px" :align-items :center :cursor :pointer
                   :background "var(--us-bg-menu-elevated-78ed26b8, #1b2129)" :color "var(--us-fg-base-elevated-88b39708, #f4f6f8)"
                   :box-shadow "0 6px 24px rgba(0,0,0,.3)" :font "14px/1.4 Dinsical,system-ui,sans-serif"}}
     [:img {:alt "" :width 32 :height 32 :src "/s/images/notice-icons/refresh@32x32@2x_ab6bb194533a9a9514fbdda4a60c7ef0.png"}]
     [:div {:style {:flex 1}}
      (if blocking?
        [:div {:style {:font-weight 600}} "Boards was updated on the server — reload to continue"]
        [:<>
         [:div {:style {:font-weight 600}} "Boards is ready to update"]
         [:div {:style {:opacity 0.8}} "Click to refresh"]])]
     (when-not blocking?
       [:button {:type :button :aria-label "Close" :style {:border :none :background :none :color :inherit :cursor :pointer :font-size "16px"}
                 :on-click (fn [^js e] (.stopPropagation e) (flow/dispatch :app.version.state/dismiss-new-version-popup))}
        "×"])])))

(defn- renew-href [url]
  (str url (if (re-find #"\?" url) "&" "?") "next=" (js/encodeURIComponent (str js/location.pathname js/location.search))))

(defn session-notice
  "Checks every 30 seconds and shows the notice when it applies."
  []
  (r/with-let [now (r/atom (js/Date.))
               timer (js/setInterval (fn []
                                       (let [t (js/Date.)]
                                         (reset! now t)
                                         (flow/dispatch ::actionbar/check t)))
                                     30000)
               _ (flow/dispatch ::actionbar/check (js/Date.))]
    (let [expires (<sub ::actionbar/session-expires)]
      (when (and expires (<sub ::actionbar/saml-session-expiry-notice-showing?))
        (let [expired? (>= (.getTime @now) (.getTime expires))
              minutes (max 1 (js/Math.ceil (/ (- (.getTime expires) (.getTime @now)) 60000)))]
          [:div {:role :alert :data-wc "sso-session-notice"
                 :style {:position :fixed :right "16px" :bottom "72px" :z-index 1001 :width "320px" :padding "14px"
                         :border-radius "8px" :display :flex :gap "12px" :align-items :flex-start
                         :background "var(--us-bg-menu-elevated-78ed26b8, #1b2129)" :color "var(--us-fg-base-elevated-88b39708, #f4f6f8)"
                         :box-shadow "0 6px 24px rgba(0,0,0,.3)" :font "14px/1.4 Dinsical,system-ui,sans-serif"}}
           [:img {:alt "" :width 32 :height 32
                  :src (if expired?
                         "/s/images/notice-icons/session-expired@32x32@2x_6cbc1b82f5588fa3fbeb84bf431fe0ba.png"
                         "/s/images/notice-icons/session-expiring@32x32@2x_132ab05f93851975131f1f1abcb6ba11.png")}]
           [:div {:style {:flex 1}}
            [:div {:style {:font-weight 600 :margin-bottom "4px"}} (if expired? "Session expired" "Session expiring soon")]
            [:div {:style {:opacity 0.8 :margin-bottom "10px"}}
             (if expired?
               "Your SSO session has expired"
               (str "Your SSO session will expire in " minutes (if (= 1 minutes) " minute." " minutes.")))]
            [:div {:style {:display :flex :gap "8px"}}
             [styled-button {:size :xxs :variant :primary :tint :green :href (renew-href (or (<sub ::actionbar/renew-url) "/auth/login"))}
              [centered (if expired? "Renew session" "Extend session")]]
             (when-not expired?
               [styled-button {:size :xxs :variant :secondary
                               :on-click #(flow/dispatch ::actionbar/clear-saml-session-expiry-notice)}
                [centered "Dismiss"]])]]])))
    (finally (js/clearInterval timer))))

(defn plan-notice
  "A workspace whose trial ended or whose subscription lapsed is read-only:
  a bar says so and offers to choose a plan (admins) or whom to ask.
  Nothing is deleted."
  []
  (let [ws (<sub :workspace.state.get/active-workspace)
        lapsed (get-in ws [:entitlement :lapsed])]
    (when (and lapsed (not (:guest ws)))
      [:div {:role :alert :data-wc "plan-notice"
             :style {:position :fixed :left "50%" :top "10px" :transform "translateX(-50%)" :z-index 998 :max-width "640px"
                     :padding "10px 14px" :border-radius "8px" :display :flex :gap "12px" :align-items :center
                     :background "var(--us-bg-menu-elevated-78ed26b8, #1b2129)" :color "var(--us-fg-base-elevated-88b39708, #f4f6f8)"
                     :box-shadow "0 6px 24px rgba(0,0,0,.3)" :font "14px/1.4 Dinsical,system-ui,sans-serif"}}
       [:div {:style {:flex 1}}
        [:b (if (= "trial-ended" lapsed) "Your trial has ended." "This workspace's subscription has ended.")]
        " " (:name ws) " is read-only until it has a plan; nothing is deleted."]
       (if (:admin ws)
         [styled-button {:variant :primary :tint :green :size :s
                         :on-click #(flow/dispatch :workspace.settings.state/open-settings :billing)}
          [centered "Choose a plan"]]
         [:span {:style {:opacity 0.8}} "Ask an admin to choose a plan."])])))
