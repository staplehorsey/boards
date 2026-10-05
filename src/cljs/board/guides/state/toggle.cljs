(ns board.guides.state.toggle
  "Holding ` turns snapping off; holding defmod hides the guides (and turns
  snapping to objects off). Original: board.guides.state.toggle (pN, J2c;
  main.js:445563-445564)."
  (:require [red.keyboard]
            [uni.flow :as flow]))

(flow/reg-sub ::no-snap? (fn [down? _] down?) [:red.keyboard/key-down? "`"])
(flow/reg-sub ::hide-guides? (fn [down? _] down?) [:red.keyboard/key-down? :defmod])
