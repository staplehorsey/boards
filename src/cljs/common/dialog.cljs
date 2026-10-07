(ns common.dialog
  "A modal dialog over a scrim. Original: aY (main.js:461806)."
  (:require [red.keyboard.views :as kb]
            [reagent.core :as r]
            [uni.core :refer [css cx]]))

(defn dialog
  "A scrim that closes the dialog on a click on itself and on escape; its
  children are the dialog. Original: aY (without the focus trap, bXd)."
  [{:keys [class on-close aria-labelledby dark-bg?]} & children]
  (r/with-let [el (atom nil) down-target (atom nil) up-target (atom nil)]
    [:div {:role :dialog :tab-index 0 :aria-labelledby aria-labelledby :aria-modal true
           :ref #(reset! el %)
           :class (cx (if dark-bg?
                        ;; The dark scrim of the PDF viewer.
                        "us-c028f38c us-8d6d3ad3 us-095ad1d2 us-44a0e978 us-53606eab us-a7b331c0 us-3965c3a6 us-7a44c297 us-cb974c54 us-29a0b051 us-2c0f3c06 us-4286499f"
                        (css :align-items :flex-start :background-color (v :bg-scrim) :display :flex :height "100%"
                             :justify-content :center :left 0 :outline-style :none :overflow :auto
                             :overscroll-behavior :contain :padding-block "14vh" :padding-inline "16px"
                             :position :absolute :top 0 :width "100%"))
                      class)
           :on-mouse-down-capture #(reset! down-target (.-target %))
           :on-mouse-down #(.stopPropagation %)
           :on-mouse-up-capture #(reset! up-target (.-target %))
           :on-click-capture (fn [^js e]
                               (when (and on-close (= @el (.-target e) @down-target @up-target))
                                 (.stopPropagation e)
                                 (on-close e)))}
     (when on-close [kb/bindings {"esc" (fn [] (on-close nil) true)} :modal? true])
     (into [:<>] children)]))
