(ns items.icon.views
  "The item icon's picker popup under the titlebar's icon: the icon search and
  grid (icon.views) over a row of colors to choose from. Original: TBe and ITd
  with the color dots BTd (main.js:247218, 229710-229767).
  Picking an icon sets the item's icon (ZSa), a color its color (aTa)."
  (:require [common.elevated :refer [elevated]]
            [common.tooltip :refer [tooltip]]
            [icon.state :as icon-state]
            [icon.views :as icon-views]
            [items.icon.state :as state]
            [items.state.ops]
            [red.keyboard.views :as kb]
            [theme.model :as theme]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private instance-id :icon-picker/item-icon)

(defn- color-dot [{:keys [item-id color selected? on-color]}]
  [tooltip {:tooltip (theme/color-name theme/default-theme color) :alignment :top :distance 16}
   [:button {:type :button :role :radio :aria-checked (boolean selected?) :data-wc "icon-color"
             :aria-label (theme/color-name theme/default-theme color)
             :on-click #(if on-color (on-color color) (flow/dispatch :items.state.ops/update-item item-id state/set-color color))
             :style {:display :flex :align-items :center :justify-content :center :width "29px" :height "29px"
                     :border-style :none :background-color "#0000" :cursor :pointer}}
    [:span {:style {:display :block :width "18px" :height "18px" :border-radius "50%"
                    :background-color (theme/csscol theme/default-theme color)
                    :box-shadow (when selected? "0 0 0 2px var(--us-bg-menu-elevated-78ed26b8, #29353f), 0 0 0 4px #fff")}}]]])

(defn- colors-row [item-id {:keys [color on-color]}]
  (let [selected (or color (<sub ::state/item-color item-id))]
    [:div {:role :radiogroup :aria-label "Choose a color"
           :style {:display :flex :align-items :center :justify-content :space-between :padding "8px 12px"
                   :box-sizing :border-box :height "46px"}}
     (for [c state/colors]
       ^{:key c} [color-dot {:item-id item-id :color c :selected? (= c selected) :on-color on-color}])]))

(defn- appearance
  "The picker's look for an icon in `color`. Original: aWd (over the defaults PVd)."
  [color]
  (let [picked (or (let [{c :color f :fill} (icon-state/color-style color true)] (or c f)) "#9C42E4")]
    {:icon-vert-spacing 0 :icon-color "currentColor" :icon-size 16 :icon-horiz-spacing 0
     :selected-set-style {"--icon-lookup-picked-color" picked}
     :inner-radius 9
     :focused-icon-style {:color picked}
     :cols 11
     :focused-set-class (cx (css :background-color "var(--icon-lookup-picked-color)") (css :color (v :fg-on-color)))
     :focused-set-style {"--icon-lookup-picked-color" picked}
     :icon-padding 8
     :focused-icon-class (css :background-color (v :bg-icon-elevated-selected))
     :selected-set-class (cx (:selected-set-class icon-views/default-appearance)
                             (css :background-color "var(--icon-lookup-picked-color)"))
     :focused-icon-color "currentColor"}))

(defn popup
  "The popup of item `item-id`, under its icon. Something else than the item
  keeps the choice (a team's icon is the team's) when `:color` (the current
  color) and `:on-icon` and `:on-color` (called with the choice) are given."
  [{:keys [item-id on-close on-icon on-color id] :as props}]
  (let [color (or (:color props) (<sub ::state/item-color item-id))]
    [elevated {}
     ;; The original's medium menu box ($W.AQ: us-b714648c us-cb9d2777 us-795f0aa8 ... us-c54f19f1),
     ;; absolute under the icon (top 32px), 354px high, without padding, and over the pane's
     ;; content (z-index 800: the board's toolbar is under it).
     [:div {:id id :data-wc "select-icon-popup" :on-mouse-down #(.stopPropagation %)
            :class "us-b714648c us-cb9d2777 us-795f0aa8 us-29a0b051 us-65229611 us-7eaebaca us-ee7f8558 us-8d68781e us-c54f19f1"
            :style {"--shortcut-bg-color" "var(--us-bg-shortcut-elevated-d8f0b109)"
                    "--shortcut-color" "var(--us-fg-base-elevated-88b39708)"}}
      [kb/bindings {"esc" (fn [] (on-close) true)} :modal? true]
      [icon-views/picker {:instance-id instance-id
                          :appearance (appearance color)
                          :on-select (fn [icon-name & _]
                                       (if on-icon
                                         (on-icon icon-name)
                                         (flow/dispatch :items.state.ops/update-item item-id state/set-icon-name icon-name)))
                          :on-cancel on-close
                          :footer [colors-row item-id props]}]]]))

(defn reset-picker!
  "Starts the picker on the icon shown (`icon-name`, which becomes a recent icon, so the picker
  has it to show), filled, with up to 6 recent icons and `default-search` (the item's title,
  in lower case) searched, or no search when nothing matches it. Original: the lU of VBe's
  click handler."
  ([] (reset-picker! nil))
  ([{:keys [icon-name default-search]}]
   (flow/dispatch-sync ::icon-state/reset-tool instance-id
                       :selected-icon-names (when icon-name [icon-name])
                       :deco :fill
                       :max-recent-icons 6
                       :default-search default-search)))
