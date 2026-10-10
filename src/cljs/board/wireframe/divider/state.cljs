(ns board.wireframe.divider.state
  "Placing a wireframe line: the release adds it. Original:
  board.wireframe.divider.state (add-finish)."
  (:require [board.movable.views.add :as add-views]
            [uni.flow :as flow]))

;; The line is the placeholder drawn from the press to the pointer, in any
;; direction (board.wireframe.divider.endpoint); adding it is as for any placed
;; object.
(flow/reg-event ::add-finish (fn [db vk] (add-views/add-finish db vk)))
