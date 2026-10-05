(ns board.guides.state
  "How close objects come before they snap. Original: board.guides.state
  (p2c; main.js:214075, 445912)."
  (:require [board.grid.state]
            [board.guides.model :as model]
            [board.viewport.state :as viewport]
            [uni.flow :as flow]))

(flow/reg-sub ::snap-distance
              ;; Original: p2c, the mode's distance on screen or half the grid,
              ;; whichever is larger.
              (fn [db vk]
                (max (* model/snap-distance (flow/sub db ::viewport/zoom vk))
                     (flow/sub db :board.grid.state/snap-distance vk))))
