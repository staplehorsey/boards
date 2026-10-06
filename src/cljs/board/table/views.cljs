(ns board.table.views
  "What a selected table shows over the canvas: a button at its right to add
  a column and one under it to add a row. Original: the table's
  add-column and add-row buttons (board.table.* views).
  TODO(port): the bars of grips along the top and left (to select, move and
  resize columns and rows, and their menus)."
  (:require [board.movable.views.selection :as selection]
            [board.table.state]
            [uni.flow :as flow]))

(defmethod selection/quickadd* :fresh-table [object vk]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        id (:item-id object)
        button (fn [k center event]
                 ^{:key k}
                 [selection/overlay-button {:viewport-key vk :center center :icon :add-20
                                            :on-mouse-down (fn [^js e] (.preventDefault e) (.stopPropagation e))
                                            :on-click #(flow/dispatch event vk id)}])]
    [:g
     (button :column {:x (+ x width 18) :y (+ y (/ height 2))} :board.table.state/add-column)
     (button :row {:x (+ x (/ width 2)) :y (+ y height 18)} :board.table.state/add-row)]))
