(ns board.object.state.create
  "Saving the style of objects as their kind's default. Original:
  board.object.state.create (P0d, Q0d, SU; main.js:232263-232287)."
  (:require [board.object.state.default-style :as default-style]
            [board.selection.state :as selection]
            [items.state]
            [uni.flow :as flow]))

(flow/reg-event ::save-default-style-for-objects default-style/save-default-style)

(defn save-default-style-for-selected-objects
  "Original: Q0d."
  [db vk]
  (if-let [objects (seq (flow/sub db ::selection/selected-objects vk))]
    (default-style/save-default-style db objects)
    db))

(flow/reg-event ::save-default-style-for-selected-objects save-default-style-for-selected-objects)

(defn save-default-style-for-ids
  "Saves the style of the objects `ids` as their kinds' default, after a style was chosen for
  them in the bar. Original: the style changes of the bar keep the style for the next object of
  the kind (SU, main.js:232277)."
  [db ids]
  (if-let [objects (seq (keep #(flow/sub db :items.state/item %) ids))]
    (default-style/save-default-style db objects)
    db))

(flow/reg-event ::save-default-style-for-ids save-default-style-for-ids)
