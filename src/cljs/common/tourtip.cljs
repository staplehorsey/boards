(ns common.tourtip
  "A tip that points at an element from the right: a picture, a heading, a text
  and a button to dismiss it. Original: p3f."
  (:require [common.button :as button]
            [common.elevated :as elevated]
            [reagent.core :as r]
            [uni.core :refer [css cx]]))

(defn- anchor-position
  "Where the tip's arrow lands: just right of the element `anchor-id`, in the
  middle of its height; nil while there is no such element."
  [anchor-id]
  (when-let [el (.getElementById js/document anchor-id)]
    (let [rect (.getBoundingClientRect el)]
      {:x (+ (.-x rect) (.-width rect) 30) :y (+ (.-y rect) (js/Math.floor (/ (.-height rect) 2)))})))

(defn tourtip
  "`props`: :title, :text, :image (a URL) and :aspect-ratio of it, :anchor-id
  (of the element it points at), :on-show (called once, as it first shows) and
  :on-dismiss (the button, \"Got it\")."
  [{:keys [on-show]}]
  (let [position (r/atom nil)
        shown? (atom false)
        measure! (fn [anchor-id] (reset! position (anchor-position anchor-id)))]
    (r/create-class
     {:component-did-mount (fn [this]
                             (measure! (:anchor-id (r/props this)))
                             (when (and on-show (not @shown?)) (reset! shown? true) (on-show)))
      :component-did-update (fn [this _] (let [p (anchor-position (:anchor-id (r/props this)))]
                                           (when (not= p @position) (reset! position p))))
      :reagent-render
      (fn [{:keys [title text image aspect-ratio anchor-id on-dismiss]}]
        (let [{:keys [x y]} (or @position {:x 0 :y 0})]
          [:div {:class (cx "us-397f62a5"
                          (css :display :flex :align-items :center :position :fixed :width 0 :height 0 "us-dcf99de2 us-a898a0b0"
                               :z-index 800 :opacity 0))
                 :style {:left x :top y}}
           [:div {:class (css :position :relative :flex-shrink 0 :background-color (v :bg-menu-elevated) :border-radius "8px"
                              :box-shadow "0 2px 8px #00000040" :color (v :fg-base-elevated) :padding "16px" :width "280px")}
            [:div {:class (css :height "32px" :overflow :hidden :position :absolute :right "100%" :transform "translateY(-50%)"
                               :width "16px")
                   :style {:top "50%"}}
             [:div {:class (css :position :absolute :top "50%" :transform "translate(8px,-8px)" :width "16px" :height "16px")}
              [:div {:class (css :background-color (v :bg-menu-elevated) :border-radius "2px" :box-shadow "1.5px 1.5px 8px #00000040"
                                 :transform "rotate(45deg)" :width "100%" :height "100%")}]]]
            [:img {:src image :style {:aspect-ratio aspect-ratio}
                   :class (css :border-radius "4px" :display :block :margin-bottom "16px" :width "100%")}]
            [:h2 {:class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 500 :line-height 1
                              :line-height 1 :margin-bottom "6px")}
             title]
            [:p {:class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1
                             :color (v :fg-toolbar-muted) :line-height 1.4 :margin-bottom "12px")}
             text]
            [elevated/elevated {}
             [button/styled-button {:variant :primary :tint :green :size :s :class (css :width "100%") :on-click on-dismiss}
              "Got it"]]]]))})))
