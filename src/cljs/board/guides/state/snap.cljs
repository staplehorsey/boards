(ns board.guides.state.snap
  "Snapping a rect to the objects in a viewport (their edges, centers and
  spacings) or else to the grid. Original: board.guides.state.snap (u4c,
  v4c; main.js:215503-215513, 446728-446733)."
  (:require [board.grid.state]
            [board.guides.model :as model]
            [board.guides.state :as guides]
            [board.guides.state.alignment :as alignment]
            [board.guides.state.spacing :as spacing]
            [board.viewport.state :as viewport]
            [uni.flow :as flow]))

(defn snap-rect
  "Original: u4c. The snap points are read as the views hold them (M2a)."
  [db vk r]
  (model/snap-rect r
                   (flow/sub db ::guides/snap-distance vk)
                   (flow/sub-cached db ::alignment/active-snap-points vk)
                   (flow/sub-cached db ::spacing/active-snap-points vk)
                   (flow/sub db :board.grid.state/grid-size vk)))

(flow/reg-sub ::snap-rect (fn [db vk r] (snap-rect db vk r)))
(flow/reg-sub ::snap-rect-in-focused-pane
              ;; Original: v4c.
              (fn [db r] (snap-rect db (flow/sub db ::viewport/focused-pane-viewport-key) r)))
