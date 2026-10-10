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
            [common.notice :as notice]
            [uni.core :refer [css]]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn update-notice
  "Boards is ready to update: Click to refresh. Original: tde (the notice
  card, $W.pde, with the refresh figure)."
  []
  (when (<sub :app.version.state/show-new-version-popup?)
    (let [blocking? (<sub :app.version.state/client-too-old?)]
      [notice/notice {:role :alert :data-wc "update-notice" :blocking? blocking?
                      :title (if blocking? "Boards was updated on the server — reload to continue" "Boards is ready to update")
                      :figure [notice/figure "/s/images/notice-icons/refresh@32x32@2x_ab6bb194533a9a9514fbdda4a60c7ef0.png"]
                      :description "Click to refresh"
                      :on-click #(js/location.reload)
                      :on-close (when-not blocking? #(flow/dispatch :app.version.state/dismiss-new-version-popup))}])))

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
          ;; Original: Cme's notice: Extend (or Renew) session, and the × until it expired.
          [notice/notice {:role :alert :data-wc "sso-session-notice"
                          :title (if expired? "Session expired" "Session expiring soon")
                          :figure [notice/figure (if expired?
                                                   "/s/images/notice-icons/session-expired@32x32@2x_6cbc1b82f5588fa3fbeb84bf431fe0ba.png"
                                                   "/s/images/notice-icons/session-expiring@32x32@2x_132ab05f93851975131f1f1abcb6ba11.png")]
                          :description (if expired?
                                         "Your SSO session has expired"
                                         (str "Your SSO session will expire in " minutes (if (= 1 minutes) " minute." " minutes.")))
                          :on-close (when-not expired? #(flow/dispatch ::actionbar/clear-saml-session-expiry-notice))}
           [styled-button {:size :xxs :variant :primary :href (renew-href (or (<sub ::actionbar/renew-url) "/auth/login"))}
            [centered (if expired? "Renew session" "Extend session")]]])))
    (finally (js/clearInterval timer))))

(defn plan-notice
  "A workspace whose trial ended or whose subscription lapsed is read-only:
  a bar says so and offers to choose a plan (admins) or whom to ask.
  Nothing is deleted."
  []
  (let [ws (<sub :workspace.state.get/active-workspace)
        lapsed (get-in ws [:entitlement :lapsed])]
    (when (and lapsed (not (:guest ws)))
      [notice/notice {:role :alert :data-wc "plan-notice"
                      :title (if (= "trial-ended" lapsed) "Your trial has ended." "This workspace's subscription has ended.")
                      :description (str (:name ws) " is read-only until it has a plan; nothing is deleted.")}
       (if (:admin ws)
         [styled-button {:variant :primary :size :xxs
                         :on-click #(flow/dispatch :workspace.settings.state/open-settings :billing)}
          [centered "Choose a plan"]]
         [:span {:class (css :color (v :fg-subtler-elevated) :font-size "14px")} "Ask an admin to choose a plan."])])))

(defn notices
  "With a server: the SSO session notice (Cme), the update popup (tde) and
  the lapsed plan's notice, stacked at the bottom right as the original's
  notices are."
  []
  [notice/stack
   [session-notice]
   [update-notice]
   [plan-notice]])
