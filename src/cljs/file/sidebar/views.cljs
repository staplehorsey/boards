(ns file.sidebar.views
  "The file sidebar's sliding container. Original: jBh/gBh/bBh (main.js:330490-330570)."
  (:require [common.button :as button]
            [common.resize :as resize]
            [file.sidebar.state :as state]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- rect-of [^js el]
  (let [r (.getBoundingClientRect el)]
    {:x (.-x r) :y (.-y r) :width (.-width r) :height (.-height r)}))

(defn- report-rect! [el] (when el (flow/dispatch ::state/set-sidebar-rect (rect-of el))))

(defmulti sidebar-content*
  "A sidebar's content by its key. Original: file.sidebar.views/sidebar-content* (fBh)."
  (fn [key _args _width] key))
(defmethod sidebar-content* :default [key _ _] (js/console.error "No sidebar content defined for" key) nil)

(defmulti sidebar-header*
  "A sidebar's header content by its key. Original: file.sidebar.views/sidebar-header* (ZAh)."
  (fn [key _args _width] key))
(defmethod sidebar-header* :default [_ _ _] nil)

(defmulti on-sidebar-header-close
  "Runs when a sidebar is closed from its header. Original: $Ah."
  (fn [key _event] key))
(defmethod on-sidebar-header-close :default [_ _] nil)

(defn- header
  "Original: aBh."
  [{:keys [key args]} width]
  [:div {:class (css :height "51px" :width "100%" :display :flex :align-items :center :border-top-color (v :border-subtle)
                     :border-top-width "1px" :border-top-style :solid :border-bottom-color (v :border-subtle)
                     :border-bottom-width "1px" :border-bottom-style :solid)}
   [:div {:class (css :flex-grow 1)} (sidebar-header* key args (- width 50))]
   [button/button {:class (cx (css :width "48px" :height "50px" :color (v :fg-subtler))
                              [(css "&:hover" {:color (v :fg-subtle)})])
                   :on-click (fn [e]
                               (flow/dispatch ::state/close-sidebar)
                               (on-sidebar-header-close key e))}
    [button/button-icon :close-20]]])

(defn- container
  "Original: gBh."
  [{:keys [anim sidebar width]}]
  [resize/observer {:on-resize (fn [entries] (some-> (first entries) .-target report-rect!))}
   [:div {:ref report-rect!
          :class (cx (css :flex-shrink 0 :transition :width :transition-duration ".1s" :position :relative
                          :background-color (v :bg-panel) :box-shadow "-2px 0 2px #00000008" :z-index 1)
                     (if (= :hidden anim) (css :visibility :hidden) (css :visibility :visible))
                     (css :overflow :hidden))
          :style {:width (if (contains? #{:visible-zero :hidden} anim) 0 width)}}
    (when sidebar
      [:div {:class (css :position :absolute :top 0 :left 0 :height "100%" :display :flex :flex-direction :column
                         :align-items :stretch)
             :style {:width width}}
       [header sidebar width]
       [:div {:class (css :flex-grow 1 :min-height 0 :width "100%" :position :relative)}
        (sidebar-content* (:key sidebar) (:args sidebar) width)]])]])

(defn sidebar
  "Slides the sidebar in and out. Original: jBh."
  []
  (r/with-let [state (r/atom {:anim :hidden})
               settle! (fn [to from]
                         (js/setTimeout #(swap! state (fn [m] (if (= (:anim m) from)
                                                                (cond-> (assoc m :anim to) (= :hidden to) (dissoc :sidebar))
                                                                m)))
                                        100))]
    (let [s (<sub ::state/sidebar)
          {:keys [anim] :as current} @state]
      (cond
        (and s (= :hidden anim))
        (do (swap! state assoc :sidebar s :width (<sub ::state/sidebar-width) :anim :visible-reveal)
            (settle! :visible :visible-reveal))

        (and s (not= s (:sidebar current)))
        (swap! state assoc :sidebar s :width (<sub ::state/sidebar-width))

        (and s (= :visible anim))
        (flow/dispatch ::state/did-open-sidebar)

        (and (nil? s) (= :visible anim))
        (do (swap! state assoc :anim :visible-zero) (settle! :hidden :visible-zero))

        (and (nil? s) (= :hidden anim))
        (do (flow/dispatch ::state/did-close-sidebar) (swap! state dissoc :sidebar)))
      [container @state])))
