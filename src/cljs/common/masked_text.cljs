(ns common.masked-text
  "Single-line text that fades out at its edges when it overflows and scrolls
  into view on hover (original: $W.CY, main.js:451189)."
  (:require [common.resize :as resize]
            [reagent.core :as r]
            [uni.core :refer [css cx]]))

(def ^:private mask-image
  "linear-gradient(90deg, transparent 0, black var(--mask-left, 0px), black calc(100% - var(--mask-right, 0px)), transparent)")

(defn- clamp [x lo hi] (max lo (min hi x)))

(defn masked-text [{:keys [mask-left mask-right speed set-width? class style delay]
                    :or {mask-left 0 mask-right 0 speed 11 delay 600}} & children]
  (r/with-let [outer (atom nil)
               inner (atom nil)
               overflow (r/atom 0)
               mask-animation (atom nil)
               scroll-animation (atom nil)
               width (r/atom nil)
               measure! (fn []
                          (when-let [o @outer]
                            (when-let [i @inner]
                              (when set-width? (reset! width (.-clientWidth o)))
                              (reset! overflow (max 0 (- (.-scrollWidth i) (.-clientWidth o)))))))
               stop! (fn []
                       (some-> @mask-animation .cancel) (reset! mask-animation nil)
                       (some-> @scroll-animation .cancel) (reset! scroll-animation nil))
               start! (fn []
                        (measure!)
                        (when (pos? @overflow)
                          (stop!)
                          (let [total (max 1 (.-scrollWidth @inner))
                                shift (- (- @overflow) mask-right)
                                pause (clamp (- 1 (/ mask-right total)) 0.01 0.99)
                                timing #js {:delay delay :duration (* speed (+ @overflow mask-right)) :easing "linear" :fill "forwards"}
                                px #(str % "px")]
                            (reset! mask-animation
                                    (.animate @outer (clj->js [{"--mask-left" (px mask-left) "--mask-right" (px mask-right) :offset 0}
                                                               {"--mask-left" (px mask-left) "--mask-right" (px mask-right) :offset pause}
                                                               {"--mask-left" (px mask-left) "--mask-right" "0px" :offset 1}])
                                              timing))
                            (reset! scroll-animation
                                    (.animate @inner (clj->js [{:transform "translate3d(0,0,0)" :offset 0}
                                                               {:transform (str "translate3d(" shift "px,0,0)") :offset pause}
                                                               {:transform (str "translate3d(" shift "px,0,0)") :offset 1}])
                                              timing)))))]
    [resize/observer {:on-resize measure!}
     [:span {:class (cx (css :display :block :overflow :hidden :white-space :nowrap) class)
             :style (merge {"--mask-left" "0px"
                            "--mask-right" (when (pos? @overflow) (str mask-right "px"))
                            :width @width
                            :mask-image mask-image}
                           style)
             :ref (fn [el] (when el (reset! outer el) (measure!)))
             :on-mouse-enter start!
             :on-mouse-leave stop!}
      [:span {:ref #(reset! inner %)
              :class (css :display :inline-flex :align-items :inherit :column-gap :inherit :row-gap :inherit :flex-shrink 0)}
       (into [:<>] children)]]]
    (finally (stop!))))
