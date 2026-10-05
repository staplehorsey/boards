(ns common.dialog
  "A modal dialog over a scrim. Original: aY (main.js:461806)."
  (:require [red.keyboard.views :as kb]
            [reagent.core :as r]
            [uni.core :refer [css cx]]))

(defn dialog
  "A scrim that closes the dialog on a click on itself and on escape; its
  children are the dialog. Original: aY (without the focus trap, bXd)."
  [{:keys [class on-close aria-labelledby]} & children]
  (r/with-let [el (atom nil) down-target (atom nil) up-target (atom nil)]
    [:div {:role :dialog :tab-index 0 :aria-labelledby aria-labelledby :aria-modal true
           :ref #(reset! el %)
           :class (cx (css :align-items :flex-start :background-color (v :bg-scrim) :display :flex :height "100%"
                           :justify-content :center :left 0 :outline-style :none :overflow :auto
                           :overscroll-behavior :contain :padding-block "14vh" :padding-inline "16px"
                           :position :absolute :top 0 :width "100%")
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
