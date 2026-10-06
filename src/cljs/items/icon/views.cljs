(ns items.icon.views
  "The item icon's picker popup under the titlebar's icon: the icon search and
  grid (icon.views) over a row of colors to choose from. Original: TBe and ITd
  with the color dots BTd (main.js:247218, 229710-229767).
  The icon grid draws from icon partitions, which the local build doesn't ship (see
  icon.state), so no icon shows or can be picked, as in the reference; the colors can."
  (:require [common.elevated :refer [elevated]]
            [common.tooltip :refer [tooltip]]
            [icon.state :as icon-state]
            [icon.views :as icon-views]
            [items.icon.state :as state]
            [items.state.ops]
            [red.keyboard.views :as kb]
            [theme.model :as theme]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private instance-id :icon-picker/item-icon)

(defn- color-dot [{:keys [item-id color selected?]}]
  [tooltip {:tooltip (theme/color-name theme/default-theme color) :alignment :top :distance 16}
   [:button {:type :button :role :radio :aria-checked (boolean selected?) :data-wc "icon-color"
             :aria-label (theme/color-name theme/default-theme color)
             :on-click #(flow/dispatch :items.state.ops/update-item item-id state/set-color color)
             :style {:display :flex :align-items :center :justify-content :center :width "29px" :height "29px"
                     :border-style :none :background-color "#0000" :cursor :pointer}}
    [:span {:style {:display :block :width "18px" :height "18px" :border-radius "50%"
                    :background-color (theme/csscol theme/default-theme color)
                    :box-shadow (when selected? "0 0 0 2px var(--us-bg-menu-elevated-78ed26b8, #29353f), 0 0 0 4px #fff")}}]]])

(defn- colors-row [item-id]
  (let [selected (<sub ::state/item-color item-id)]
    [:div {:role :radiogroup :aria-label "Choose a color"
           :style {:display :flex :align-items :center :justify-content :space-between :padding "8px 12px"
                   :box-sizing :border-box :height "46px"}}
     (for [c state/colors]
       ^{:key c} [color-dot {:item-id item-id :color c :selected? (= c selected)}])]))

(defn popup
  "The popup of item `item-id`, under its icon."
  [{:keys [item-id on-close]}]
  (do
    [elevated {}
     [:div {:data-wc "select-icon-popup" :on-mouse-down #(.stopPropagation %)
            :style {:position :absolute :left 0 :top "34px" :z-index 20 :width "366px" :height "354px" :overflow :hidden
                    :border-radius "6px" :display :flex :flex-direction :column
                    :background-color "var(--us-bg-menu-elevated-78ed26b8)" :color "var(--us-fg-base-elevated-88b39708)"
                    :box-shadow "var(--us-shadow-strong-elevated-3fdf10a6)"}}
      [kb/bindings {"esc" (fn [] (on-close) true)} :modal? true]
      [:div {:style {:flex 1 :min-height 0}}
       [icon-views/picker {:instance-id instance-id
                           :appearance {:icon-deco? false :inner-radius 6 :cols 9}
                           :on-cancel on-close
                           :footer [colors-row item-id]}]]]]))

(defn reset-picker! []
  (flow/dispatch-sync ::icon-state/reset-tool instance-id))
