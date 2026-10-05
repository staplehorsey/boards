(ns app.snackbar.views
  "Transient notifications at the bottom of the window."
  (:require [app.snackbar.state :as state]
            [common.button :as button]
            [common.hover :refer [hoverable]]
            [common.icon :refer [icon]]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow]))

(def layer-id (str (gensym "snackbar-layer")))

(defn- progress
  "A bar that fills over the snackbar's duration. Original: Aie."
  [duration]
  [:div {:class (css :animation "snackbar-progress-duration linear 0s 1 normal forwards running us-cea321c5"
                     :position :absolute :background-color "oklch(61% .148288 249)" :height "3px" :bottom 0 :left 0)
         :style {"--snackbar-progress-duration" (str duration "ms")}}])

(defn- discard-button
  "Closes the snackbar, also on a click anywhere outside it. Original: yie."
  []
  (r/with-let [on-window-click (fn [^js e]
                                 (when-not (some-> (.-target e) (.closest (str "#" layer-id)))
                                   (state/dismiss!)))
               _ (js/window.addEventListener "click" on-window-click)]
    [button/styled-button {:variant :borderless
                           :class (cx (css :padding 0 :margin-right "8px" :color "oklch(85% .019119 248)")
                                      [(css "&:hover" {:color "#fff"})])
                           :on-click state/dismiss!}
     [icon {:icon :close-20}]]
    (finally (js/window.removeEventListener "click" on-window-click))))

(defn snackbar-content
  "Original: $W.Hie."
  [{:keys [description button-variant icon-color light? button-text duration title button-hover-style on-click style
           class button-progress? button-style can-discard?] icon-name :icon}]
  [:div {:class (cx (css :border-radius "4px" :box-shadow "0 2px 8px #00000040" "us-86d640d4")
                    (if light? (css :background-color "#fff") (css :background-color "oklch(33% .029558 248)"))
                    (css :line-height "18px" :min-height "36px" :display :flex :align-items :center)
                    class)
         :style style}
   (when icon-name
     (let [loading? (contains? #{:loading :loading-20} icon-name)]
       [icon {:width 20 :height 20
              :color (if loading? "#FFFFFF" (or icon-color "#FFFFFF"))
              :icon (if loading? :loading-20 icon-name)
              :class (cx (if (or description button-text) (css :margin-left "12px") (css :margin-left "8px"))
                         (if description (css :margin-right "10px") (css :margin-right "8px"))
                         (when loading? (css :animation "1s steps(8,end) infinite us-bd3c3d43")))}]))
   [:div {:class (cx (css :flex "1 0" :margin-block "8px")
                     (if button-text (css :margin-right "16px") (css :margin-right "14px"))
                     (cond icon-name (css :margin-left 0)
                           button-text (css :margin-left "16px")
                           :else (css :margin-left "14px")))}
    [:div {:class (cx (css :display :flex :align-items :center)
                      (if light? (css :color "oklch(33% .029558 248)") (css :color "#fff"))
                      (css :font-size "14px" :font-weight 500))}
     title]
    (when description
      [:div {:class (cx (if light? (css :color "oklch(47% .032202 248)") (css :color "oklch(85% .019119 248)"))
                        (css :font-size "13px"))}
       description])]
   (when button-text
     [hoverable {:hover-style button-hover-style}
      [:button {:type :button
                :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 500
                                :line-height 1 "us-9b995e01")
                           (css :appearance :none :height "30px" :border-radius "4px" :box-shadow "2px 2px 4px #0000001f"
                                :padding-inline "16px" :color "#fff")
                           (if (= :outline button-variant)
                             (cx (css :background-color "#0000" :border-color "oklch(62% .028346 248)" :border-width "1px"
                                      :border-style :solid)
                                 [(css "&:hover" {:background-color "#0000"})])
                             (cx (css :background-color "oklch(68% .112508 184)")
                                 [(css "&:hover" {:background-color "oklch(70% .1129 184)"})]))
                           (css :cursor :pointer :text-align :center :margin-left 0)
                           (if description
                             (css :margin-block "10px" :margin-right "10px")
                             (css :margin-block "8px" :margin-right "8px"))
                           [(css "&:disabled" {:opacity ".3"}) (css "&:disabled" {:cursor :default})]
                           [(css "&:not(:disabled):active" {:opacity ".6"})]
                           (when button-progress? (css :position :relative :overflow :hidden)))
                :on-click (or on-click state/dismiss!)
                :style button-style}
       (when button-progress? [progress duration])
       button-text]])
   (when can-discard? [discard-button])])

(defn- snackbar
  "Fades in at the bottom of the window and moves to the next snackbar after its
  duration. Original: Iie."
  [{:keys [duration] :as props}]
  [:div {:class (css :position :fixed :bottom "20px" :left "50%" :transform "translate(-50%)" :pointer-events :none
                     "us-e8150d53")}
   [:div {:class (css :animation ".2s backwards us-014b3e0e" :pointer-events :auto)
          :ref (fn [el] (when (and el duration) (state/show-next-later! duration)))}
    [:div {:class (when duration (css :animation ".2s ease snackbar-exit-delay 1 reverse forwards running us-b79e737d"))
           :style (when duration {"--snackbar-exit-delay" (str (- duration 200) "ms")})}
     [snackbar-content props]]]])

(defn snackbar-layer [{:keys [class style light?]}]
  [:div {:data-wc "snackbar" :id layer-id :class (cx (css :position :absolute) class) :style style}
   (when-let [current (flow/<sub ::state/current-snackbar)]
     ^{:key (:id current)} [snackbar (assoc current :light? light?)])])
