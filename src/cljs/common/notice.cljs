(ns common.notice
  "The original's notice card (the update popup, the SSO session notice,
  \"Open in desktop app?\"): a 389px elevated card with a 32px figure, a
  title, a description and a row of buttons, and an × that dismisses it; the
  notices stack at the bottom right. Original: $W.pde, its figure $W.nde, its
  × mde (main.js:456485, 233145-233171), and the stack (main.js:237760)."
  (:require [common.button :refer [styled-button button-icon]]
            [common.elevated :as elevated]
            [common.icon :refer [icon]]
            [uni.core :refer [css cx]]))

(defn figure
  "A notice's 32px picture. Original: $W.nde."
  [src]
  [:img {:alt "" :src src :class (css :border-radius "4px" :display :block :width "32px" :height "32px" "us-a5cd1dfa us-1dfa5a25")}])

(defn- dismiss-button
  "Original: mde."
  [on-click]
  [styled-button {:variant :borderless :size :xxs :aria {:label "Dismiss notice"}
                  :class (css :position :absolute :top "4px" :padding "4px" :right "4px")
                  :on-click (fn [^js e] (.stopPropagation e) (on-click e))}
   [icon {:icon :close-16}]
   ;; A larger target than the icon.
   [:div {:class (css :bottom 0 :left 0 :position :absolute :right "-4px" :top "-4px")}]])

(defn notice
  "[notice {:title :description :figure :pre-title :on-click :on-close :url
  :class :style :data-wc :role} & buttons]. Original: $W.pde."
  [{:keys [title description figure pre-title on-click on-close url class style data-wc role blocking?]} & buttons]
  (let [clickable? (or url on-click)]
    [elevated/elevated {}
     [:div {:class (cx (css :position :relative :width "389px") class) :style style
            :data-wc data-wc :role role :data-blocking (when blocking? "true")}
      [(if url :a :div)
       {:href url :target (when url :_blank) :on-click on-click
        :class (cx (css :align-items :flex-start :background-color (v :bg-menu-elevated) :border-radius "8px"
                        :box-shadow "0 1px 2px -.5px #0f12150a,0 2px 3px -1px #0f121514,0 3px 4px -1px #0f121514,0 6px 8px -1.5px #0f12151f"
                        :display :flex :gap "8px")
                   (when clickable?
                     (cx (css :cursor :pointer "us-0133cae6") [(css "&:hover" {:background-color (v :bg-menu-hover-elevated)})]))
                   (css :padding "12px" :transition-property "color,background-color,border-color,outline-color,text-decoration-color,fill,stroke"
                        :transition-duration ".15s" :transition-timing-function "cubic-bezier(.4,0,.2,1)" "us-1c10d89e us-f0be579f")
                   (css :transition-duration ".1s" :transition-timing-function "cubic-bezier(.4,0,.2,1)" "us-31d0fb16"))}
       (when figure [:div {:class (css :flex-shrink 0)} figure])
       [:div {:class (css :flex-grow 1)}
        (when pre-title
          [:div {:class (cx (css :text-transform :uppercase :letter-spacing ".88px" :font-family "Dinsical,system-ui,sans-serif"
                                 :font-size "11px" :font-weight 700 :line-height 1 "us-5f20575c")
                            (css :color (v :fg-subtler-elevated) :margin-bottom "4px"))}
           pre-title])
        (when title
          [:h2 {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 500 :line-height 1 "us-4dbaa50b")
                           (css :color (v :fg-base-elevated) :margin-bottom "4px"))}
           title])
        (when description
          [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1 "us-e5736bec")
                            (css :color (v :fg-subtler-elevated) :line-height 1.1
                                 :transition-property "color,background-color,border-color,outline-color,text-decoration-color,fill,stroke"
                                 :transition-duration ".15s" :transition-timing-function "cubic-bezier(.4,0,.2,1)" "us-1c10d89e us-f0be579f")
                            (css :transition-duration ".1s" :transition-timing-function "cubic-bezier(.4,0,.2,1)")
                            (when clickable? [(css ".us-0133cae6:hover &" {:color (v :fg-subtle-elevated)})]))}
           description])
        (when (seq buttons)
          (into [:div {:class (css :display :flex :align-items :center :gap "6px" :padding-top "12px")}] buttons))]]
      (when on-close [dismiss-button on-close])]]))

(defn stack
  "The notices, bottom right, 20px apart, above the board. Original: the
  notices' container (main.js:237760)."
  [& children]
  ;; Fixed and over the settings page (999), not the original's absolute at 401: the stack lives
  ;; at the root here, over every pane, and the settings are a layer rather than a route.
  (into [:div {:class (cx "us-095ad1d2 us-dcddaf2f us-e5c4b9bc us-e7bddfd9 us-79264fd7 us-9eadfcc7"
                          (css :position :fixed :z-index 1001))}]
        children))
