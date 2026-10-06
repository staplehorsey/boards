(ns board.table.views
  "What a selected table shows over the canvas: a thin outline round it that
  tints the cells. Original: the table's selection outline (data-wc
  \"table-selection-outline\"), which the original draws with its table's DOM.
  TODO(port): the bars of grips along the top and left (to select, move and
  resize columns and rows, and their menus)."
  (:require [board.contextbar.state.frame :as frame]
            [board.selection.views :as selection-views]
            [board.table.state]))

(def ^:private selected-color "var(--us-selection-rect-875f4407)")

(defn- table-outline
  "The outline of `rect`, a pixel and a half wide just outside the cells, over
  a tint of the selection color."
  [{:keys [x y width height]}]
  (let [w 1.5]
    [:g {:data-wc "table-selection-outline"}
     [:rect {:x (- x 1) :y (- y 1) :width (+ width 2) :height (+ height 2) :rx 2 :ry 2
             :fill "color-mix(in srgb,var(--us-selection-rect-875f4407) 3%,transparent)" :stroke :none
             :pointer-events :none}]
     [:rect {:x (+ (- x 1) (/ w 2)) :y (+ (- y 1) (/ w 2)) :width (- (+ width 2) w) :height (- (+ height 2) w) :rx 2 :ry 2
             :fill :none :stroke selected-color :stroke-width w :pointer-events :none}]]))

(defmethod selection-views/object-selection* :fresh-table [vk object]
  [table-outline (get-in object [:data :rect])])

;; The bar of grips along the table's top, which the context bar stays clear of.
(defmethod frame/contextbar-collision-rects :fresh-table [object]
  (let [{:keys [x y width]} (get-in object [:data :rect])]
    [{:x x :y (- y 30) :width width :height 30}]))
