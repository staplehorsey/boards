(ns common.select
  "A select field: the current option's label with a chevron, opening a menu
  of the options. Original: $W.vSf with rSf and lSf (main.js:280929-281200)."
  (:require [board.contextbar.views.controls :as controls]
            [common.fixed-menu :as fixed-menu]
            [common.hover :refer [hoverable]]
            [common.icon :refer [icon]]
            [reagent.core :as r]
            [red.content-size]
            [uni.core :refer [css cx]]
            [uni.flow :refer [<sub]]))

(defn- divider
  "Original: lSf."
  [{:keys [class style]}]
  [:div {:class (cx (css :height "1px" :background-color "oklch(60% .0289 248/.15)") class) :style style}])

(defn- options-menu
  "Original: rSf."
  [{:keys [popup-id popup- options option-component* menu-width on-change value]}]
  [:div {:class (css :padding "5px" :border-radius "3px" :background-color (v :bg-menu-elevated)
                     :border-color (v :border-base-elevated) :border-width "1px" :border-style :solid
                     :color (v :fg-base-elevated) :box-shadow "0 2px 12px #0000001f" :font-size "14px" :font-weight 500)
         :style (when menu-width {:width menu-width})
         :id popup-id}
   (for [[i {:keys [label danger? disabled?] option-value :value :as option}] (map-indexed vector options)]
     (if (= :divider option-value)
       ^{:key i} [divider {:class (css :margin-block "4px" :background-color (v :border-subtle-elevated))}]
       ^{:key option-value}
       [hoverable {:hover-style (:hover-style option)}
        [:button {:class (cx (css :border-radius "2px" :height "30px" :width "100%" :display :flex :align-items :center
                                  :padding-inline "5px" :color (v :fg-base-elevated) :white-space :nowrap :cursor :pointer)
                             (cond
                               disabled? [(css "&:hover" {:background-color (v :bg-menu-hover-elevated)})
                                          (css "&:hover" {:color (v :fg-subtler-elevated)})
                                          (css "&:hover" {:cursor :default})]
                               danger? [(css "&:hover" {:background-color "oklch(60% .1775 16)"})
                                        (css "&:hover" {:color "#fff"})]
                               :else [(css "&:hover" {:background-color "oklch(68% .112508 184)"})
                                      (css "&:hover" {:color "#fff"})])
                             (:class option))
                  :style (:style option)
                  :aria-disabled disabled?
                  :aria-selected (= value option-value)
                  ;; What the option stands for, as a native option's value (the server suites pick by it).
                  :data-value (if (keyword? option-value) (name option-value) (str option-value))
                  :role :option
                  :on-mouse-down #(.preventDefault %)
                  :on-click (fn [^js e]
                              (.stopPropagation e)
                              (when-not disabled?
                                (reset! popup- false)
                                (on-change option-value)))}
         (if option-component*
           [option-component* (assoc option :selected? (= value option-value))]
           label)]]))])

(defn select
  "[select {:value :options [{:value :label}] :on-change :disabled? :class
  :field-class :field-style :field-hover-style :style :aria :menu-align}]; :menu-align
  places the menu (common.fixed-menu), below the field at its right by default."
  [{:keys [options disabled? value field-class field-hover-style style field-style aria class menu-align] :as props}]
  (r/with-let [open- (r/atom false)
               popup-id (str (gensym "select"))
               field- (atom nil)]
    (let [selected (some #(when (= value (:value %)) %) options)]
      [:div {:class (cx (css :position :relative) class) :style style}
       [hoverable {:hover-style (when-not disabled? field-hover-style)}
        [:div (merge {:class (cx (css :display :flex :color "#fff")
                                 (if disabled?
                                   (css :background-color "#78889666" :box-shadow "0 1px 3px #0000000d")
                                   (css :background-color "oklch(62% .028346 248)" :box-shadow "0 2px 5px #0000001a"))
                                 (css :border-radius "4px" :height "30px" :padding-right "6px" :position :relative
                                      :justify-content :space-between)
                                 (when-not disabled? (css :cursor :pointer))
                                 (css :align-items :center)
                                 (when (and (not disabled?) (not field-class))
                                   [(css "&:hover" {:background-color "#788896cc"})])
                                 field-class)
                      :style field-style
                      :ref #(reset! field- %)
                      :role :listbox
                      :aria-disabled (when disabled? true)
                      :data-value (if (keyword? value) (name value) (str value))
                      :on-mouse-down #(.preventDefault %)
                      :on-click (fn [^js e]
                                  (when-not disabled? (controls/show-popup! e open- popup-id :hide-on-escape? true))
                                  (.stopPropagation e))}
                     aria)
         [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500
                                :line-height 1 "us-86e79ae0")
                           (css :margin-right "4px" :margin-left "10px")
                           (when disabled? (css :opacity ".6"))
                           (css :overflow :hidden :text-overflow :ellipsis :white-space :nowrap
                                "us-dae0b73e us-7abbff65 us-bc32e561"))}
          (:label selected)]
         [icon {:icon :chevron-down-16 :color :currentColor :height 20 :width 20
                :class (cx (css :margin-left "-2px") (if disabled? (css :opacity ".2") (css :opacity 1)))}]]]
       (when @open-
         [fixed-menu/fixed-menu {:el- field- :align (or menu-align {:x-align :right :y-distance 6}) :shrink-to-viewport? true}
          [options-menu (assoc props :popup-id popup-id :popup- open-
                               :menu-width (when (<sub :red.content-size/mini?)
                                             (some-> @field- .getBoundingClientRect .-width)))]])])))
