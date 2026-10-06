(ns board.wireframe.divider.state
  "Placing a wireframe line: the release adds it. Original:
  board.wireframe.divider.state (add-finish)."
  (:require [board.movable.views.add :as add-views]
            [uni.flow :as flow]))

;; The line is the placeholder drawn by dragging between its corners, which
;; add-move already sizes; adding it is as for any placed object.
(flow/reg-event ::add-finish (fn [db vk] (add-views/add-finish db vk)))

;; A line can be dragged out flat: it is as high as it is dragged, and ends on
;; the rect's top edge when it hasn't any height.
(defmethod add-views/min-size :w-divider [_] {:width 12 :height 0})

(defmethod add-views/on-add-move :w-divider [object]
  (assoc-in object [:data :to-rel :ry] (if (zero? (get-in object [:data :rect :height])) 0 1)))
