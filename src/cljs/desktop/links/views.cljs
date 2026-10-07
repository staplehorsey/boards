(ns desktop.links.views
  "\"Open in desktop app?\" (desktop.links.state): the popup a server's page
  shows in a browser for a board or inbox link opened from elsewhere, when
  the account has the desktop app, and the note once the link went there.
  Original: Fke (the check), Lke (the popup) and Qke (the note),
  main.js:237150-237240."
  (:require [common.button :as button]
            [desktop.links.state :as state]
            [red.router :as router]
            [reagent.core :as r]
            [reagent.dom.client :as rdc]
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

(defn- card [& children]
  (into [:div {:role "dialog" :aria-label "Open in desktop app?" :data-wc "open-in-desktop"
               :style {:position "fixed" :right 16 :bottom 16 :z-index 9500 :width 320 :box-sizing "border-box"
                       :padding "14px 16px" :border-radius "10px" :background "#1b2129" :color "#f4f6f8"
                       :box-shadow "0 8px 28px rgba(0,0,0,.28)" :font "14px/1.45 Dinsical,system-ui,sans-serif"}}]
        children))

(defn- popup []
  (r/with-let [remember? (r/atom false)]
    [card
     [:div {:style {:font-weight 600 :font-size "15px"}} "Open in desktop app?"]
     [:p {:style {:margin "6px 0 12px" :color "#c3ccd5"}} "It looks like you have the desktop app installed"]
     [:div {:style {:display "flex" :align-items "center" :gap "8px"}}
      [button/styled-button {:variant :primary :size :s :data-wc "open-in-app"
                             :on-click (fn []
                                         (flow/dispatch ::state/dismiss-popup (when @remember? :always))
                                         (open-in-app!))}
       "Open in app"]
      [button/styled-button {:variant :flat :size :s :data-wc "dismiss-open-in-app"
                             :on-click #(flow/dispatch ::state/dismiss-popup (when @remember? :never))}
       "Dismiss"]
      [:label {:style {:margin-left "auto" :display "flex" :align-items "center" :gap "6px" :font-size "13px" :color "#c3ccd5"}}
       [:input {:type "checkbox" :checked @remember? :data-wc "remember-open-in-app"
                :on-change #(swap! remember? not)}]
       "Remember choice"]]]))

(defn- opened-note
  "Original: Qke."
  []
  [card
   [:div {:style {:font-weight 600}} "Opened in the desktop app"]
   [:div {:style {:display "flex" :justify-content "flex-end" :margin-top "10px"}}
    [button/styled-button {:variant :flat :size :s :on-click #(flow/dispatch ::state/set-opened-in-desktop false)}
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
