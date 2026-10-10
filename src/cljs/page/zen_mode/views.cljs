(ns page.zen-mode.views
  "Focus mode's chrome: the exit button at the top right and the options
  button at the bottom right, which opens the switches of full screen,
  paragraph focus and typewriter mode. Original: page.zen-mode.views (IYf,
  OYf, MYf, LYf; main.js:283925-284028)."
  (:require [board.contextbar.views.controls :as c]
            [common.icon :refer [icon]]
            [common.tooltip :refer [tooltip]]
            [page.switch :as switch]
            [page.zen-mode.state :as state]
            [red.platform :as platform]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn- exit-button
  "Original: IYf."
  [item-id]
  (let [top (if (<sub ::state/fullscreen-active? item-id) 40 (if platform/desktop-app? 120 80))]
    [tooltip {:tooltip "Exit focus mode" :shortcut "esc" :alignment :left :distance 10}
     [:button {:type "button" :aria-description "Exit focus mode"
               :class "us-af9ddb49 us-7578df0f us-d4f9a0f0 us-3303311b us-549127c8 us-089367ae us-2f55575a us-0874e10e us-75801d75 us-978cff86"
               :style {:top (str top "px")}
               ;; A press doesn't take the focus: the doc's editor keeps it, as in the original.
               :on-mouse-down #(.preventDefault %)
               :on-click #(flow/dispatch ::state/set-zen-mode item-id false)}
      [icon {:icon :close-40}]]]))

(defn- option-row
  "One switch of the options menu. Original: LYf."
  [label k options]
  (let [on? (get options k (state/option-defaults k))]
    [:div {:class "us-095ad1d2 us-18c54492 us-089367ae us-6ab41a95 us-1208addb"
           :on-click #(flow/dispatch ::state/update-zen-mode-option k (not on?))}
     [:div {:class "us-5fdb58e1 us-687a0a88 us-55dfc0f6"} label]
     [switch/switch {:on? on? :span? true :class "us-d20f214e"}]]))

(defn- options
  "The button and its menu. Original: OYf (with MYf)."
  []
  (r/with-let [open? (r/atom false)]
    (let [options (<sub ::state/zen-mode-options)
          supported? (state/fullscreen-supported?)]
      [:div {:class "us-af9ddb49 us-bf18860b" :style {:bottom "0px"}}
       [:div {:class "us-29a0b051 us-3303311b us-e2b5af54"}
        [tooltip {:tooltip (when-not @open? "Options") :alignment :left :distance 10}
         [:button {:type "button" :aria-description "Options"
                   :class "us-549127c8 us-7578df0f us-d4f9a0f0 us-089367ae us-2f55575a us-0874e10e us-75801d75 us-978cff86"
                   ;; (A press keeps the doc's focus and caret, as the exit button's does.)
                   :on-mouse-down #(.preventDefault %)
                   :on-click #(c/toggle-on-click % open? :hide-on-escape? true)}
          [icon {:icon :focus-mode-settings-40}]]]
        (when @open?
          [:div {:class "us-b714648c us-cb9d2777 us-795f0aa8 us-366ec544 us-81cb602c us-c54f19f1 contextbar-theme-dark"
                 :style {"--shortcut-bg-color" "var(--us-bg-shortcut-elevated-d8f0b109)"
                         "--shortcut-color" "var(--us-fg-base-elevated-88b39708)"}
                 :on-mouse-down #(.preventDefault %)
                 :on-click #(.stopPropagation %)}
           (when supported? [option-row "Full screen" :fullscreen? options])
           [option-row "Paragraph focus" :p-focus? options]
           [option-row "Typewriter mode" :typewriter? options]])]])))

(defn zen-ui
  "The exit and options buttons of doc `item-id` in focus mode. Original:
  PYf (with IYf and OYf)."
  [item-id]
  [:div {:class "us-4bff2973 us-a11a835d" :data-wc "zen-mode"}
   [exit-button item-id]
   [options]])
