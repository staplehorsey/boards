(ns board.wireframe.annotation.state
  "Placing an annotation: the press starts, the release adds it. Original:
  board.wireframe.annotation.state (add-start, add-finish)."
  (:require [board.movable.views.add :as add-views]
            [uni.flow :as flow]))

;; The arrow's tip is where the pointer is, which the placeholder follows
;; already, so a press has nothing more to set.
(flow/reg-event ::add-start (fn [db _vk] db))

(flow/reg-event ::add-finish (fn [db vk] (add-views/add-finish db vk)))
