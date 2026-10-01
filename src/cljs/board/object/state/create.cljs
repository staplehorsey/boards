(ns board.object.state.create
  "Saving the style of objects as their kind's default. Original:
  board.object.state.create (P0d, Q0d, SU; main.js:232263-232287)."
  (:require [board.object.state.default-style :as default-style]
            [board.selection.state :as selection]
            [uni.flow :as flow]))

(flow/reg-event ::save-default-style-for-objects default-style/save-default-style)

(defn save-default-style-for-selected-objects
  "Original: Q0d."
  [db vk]
  (if-let [objects (seq (flow/sub db ::selection/selected-objects vk))]
    (default-style/save-default-style db objects)
    db))

(flow/reg-event ::save-default-style-for-selected-objects save-default-style-for-selected-objects)
