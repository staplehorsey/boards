(ns desktop.links.views
  "\"Open in desktop app?\" (desktop.links.state): the popup a server's page
  shows in a browser for a board or inbox link opened from elsewhere, when
  the account has the desktop app, and the note once the link went there.
  Original: Fke (the check), Lke (the popup) and Qke (the note),
  main.js:237150-237240."
  (:require [common.button :as button]
            [common.checkbox :refer [checkbox]]
            [common.notice :as notice]
            [desktop.links.state :as state]
            [red.router :as router]
            [reagent.core :as r]
            [reagent.dom.client :as rdc]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private loaded-at (js/performance.now))

;; The address the page was opened at: the boot takes ?item= (a shared board)
;; off it, and that is what opens in the app.
(def ^:private opened-url (when (exists? js/location) js/location.href))

(defn- open-in-app! []
  (flow/dispatch ::state/set-opened-in-desktop true)
  (set! js/location.href (state/desktop-url opened-url)))

(defn- from-elsewhere?
  "Opened from another site (or typed), not from this server's own pages."
  []
  (let [ref (str js/document.referrer)]
    (or (= "" ref) (not= (.-origin (js/URL. ref)) js/location.origin))))

(defn check!
  "On a server's page: in the desktop app, marks the account as having it;
  in a browser, opens a board or inbox link in the app (Remember choice:
  always) or asks. Original: Fke."
  []
  (if (state/desktop-app?)
    (flow/dispatch ::state/set-installed-desktop-app true)
    (let [db @flow/app-db
          url (js/URL. opened-url)
          route (router/url->route (.-pathname url))]
      (when (and (flow/sub db ::state/installed-desktop-app?)
                 (or (state/link-worth-opening? route) (.has (.-searchParams url) "item"))
                 (from-elsewhere?)
                 (not (flow/sub db ::state/opened-in-desktop?)))
        (case (state/link-preference)
          :always (when (<= (- (js/performance.now) loaded-at) 30000) (open-in-app!))
          :ask (flow/dispatch ::state/set-can-show-open-in-desktop-popup true)
          nil)))))

(defn- popup
  "Original: Lke, the notice card ($W.pde) with Open in app, Dismiss and Remember choice."
  []
  (r/with-let [remember? (r/atom false)]
    [notice/stack
     [notice/notice {:role :dialog :data-wc "open-in-desktop" :title "Open in desktop app?"
                     :figure [notice/figure "/s/images/notice-icons/open-in-desktop@32x32@2x_e95ccef143beaccaefe4874cd8db1317.png"]
                     :description "It looks like you have the desktop app installed"
                     :on-close #(flow/dispatch ::state/dismiss-popup nil)}
      [button/styled-button {:variant :primary :size :xxs :data-wc "open-in-app"
                             :on-click (fn []
                                         (flow/dispatch ::state/dismiss-popup (when @remember? :always))
                                         (open-in-app!))}
       "Open in app"]
      [button/styled-button {:variant :flat :size :xxs :data-wc "dismiss-open-in-app"
                             :on-click #(flow/dispatch ::state/dismiss-popup (when @remember? :never))}
       "Dismiss"]
      [checkbox {:checked? @remember? :data-wc "remember-open-in-app" :class (css :margin-left :auto)
                 :on-change #(reset! remember? %)}
       [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1 "us-e5736bec")
                         (css :color (v :fg-base-elevated)))}
        "Remember choice"]]]]))

(defn- opened-note
  "The link went to the app. Original: Qke (there a page over the app, \"Link
  opened in app\"; here the notice card the question was)."
  []
  [notice/stack
   [notice/notice {:role :dialog :data-wc "open-in-desktop" :title "Opened in the desktop app"
                   :figure [notice/figure "/s/images/notice-icons/open-in-desktop@32x32@2x_e95ccef143beaccaefe4874cd8db1317.png"]}
    [button/styled-button {:variant :flat :size :xxs :on-click #(flow/dispatch ::state/set-opened-in-desktop false)}
     "Continue here"]]])

(defn- layer []
  (cond
    (<sub ::state/opened-in-desktop?) [opened-note]
    (<sub ::state/show-open-in-desktop-popup?) [popup]
    :else nil))

(defonce ^:private root (atom nil))

(defn install!
  "In server mode: mounts the popup and checks the address."
  []
  (when-not @root
    (let [el (js/document.createElement "div")]
      (set! (.-id el) "boards-open-in-desktop")
      (.append js/document.body el)
      (reset! root (rdc/create-root el))
      (rdc/render @root [layer])
      (check!))))
