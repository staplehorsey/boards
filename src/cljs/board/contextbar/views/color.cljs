(ns board.contextbar.views.color
  "The color palette popover of the context bar and the freehand toolbar.
  Original: l1f, b1f, X0f, W0f (main.js:285538-285803).
  TODO(port): custom colors (the \"Add custom color\" editor, V0f)."
  (:require [board.contextbar.views.controls :as c]
            [common.icon :refer [icon]]
            [common.tooltip]
            [theme.model]))

(defmulti disabled-color?
  "Whether `color` is left out of an object's palette (an empty slot).
  Original: wlh (board.contextbar.state)."
  (fn [object _color] (get-in object [:data :object-type])))
(defmethod disabled-color? :default [_ _] false)
(doseq [t [:mindmap :note :stack]] (defmethod disabled-color? t [_ color] (= :white color)))
(doseq [t [:w-slider :w-toggle]] (defmethod disabled-color? t [_ color] (contains? #{:white :light-gray} color)))

(defn swatch
  "Original: X0f (with M0f and Q0f, which leaves a disabled color's slot empty)."
  [{:keys [theme color selected? on-click fill-fn disabled?]}]
  (if disabled?
    [:div {:class "us-f8e0cc40 us-0b5f42c2" :on-click #(.stopPropagation %)}]
    (let [name (:name (theme.model/theme-color theme color))]
      [c/grid-item {:aria-description name :aria-label name :selected? selected? :on-click on-click}
       [:svg {:class "us-e2682575" :width 22 :height 22 :view-box "0 0 22 22"}
        [:circle {:cx 11 :cy 11 :r 10 :fill (fill-fn theme color) :stroke-width (if selected? 2 1)
                  :style {:stroke (cond selected? "#fff"
                                    (= color :white) "rgba(0,0,0,.15)"
                                    :else "var(--us-border-subtle-elevated-93bac843)")}}]]])))

(def ^:private change-color-tooltip-id (str (gensym "change-color")))

(defn- add-color-button
  "Original: W0f."
  []
  [common.tooltip/tooltip {:tooltip "Add custom color" :alignment :top :distance 15}
   [:button {:type :button
             :class "us-571392bc us-013d0d63 us-089367ae us-095ad1d2 us-18c54492 us-53606eab us-f8e0cc40 us-0b5f42c2 us-776e4857 us-87e7337f"}
    [icon {:icon :add-12 :class "us-7d0a423a us-638377f9" :width 20 :height 20}]]])

(defn palette
  "A popover of color swatches; picking one calls `on-change`. With
  `can-add?` it ends with the add color button. Original: l1f (with b1f)."
  [{:keys [id theme colors active-color fill-fn on-change can-add? disabled-colors visible? arrow-pos class style]
    :or {fill-fn theme.model/csscol visible? true}}]
  [c/popover {:id id :visible? visible? :arrow-pos arrow-pos
              :class (str class " us-6dcb5fee us-bf33847e")
              :style style}
   [:div {:class "us-4bff2973 us-14d2eb58" :data-tooltip-id change-color-tooltip-id}
    [:div {:class "us-4976c5c0 us-79e5b02a" :style {:grid-template-columns "repeat(4, 0fr)"}}
     (for [color colors]
       ^{:key color}
       [swatch {:theme theme :color color :selected? (= color active-color) :fill-fn fill-fn
                :disabled? (contains? (set disabled-colors) color)
                :on-click #(on-change color)}])
     (when can-add? [add-color-button])]]])
