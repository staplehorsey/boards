(ns board.object.state.default-style
  "Default object styles of a board. Original: L0d/M0d (main.js:232252-232260)."
  (:require [items.state]
            [items.state.ops :as ops]
            [uni.flow :as flow]))

(defn copy-default-style-to-woc
  "Copies the board's saved default style into its working copy."
  [db {:keys [file-id]}]
  (assoc-in db [:items file-id :woc :default-style]
            (get-in (flow/sub db :items.state/item file-id) [:data :default-style])))

(flow/reg-event ::copy-default-style-to-woc copy-default-style-to-woc)

(defmulti style-key
  "Which saved default style an object's style updates. Original: PU."
  (fn [object] (get-in object [:data :object-type])))
(defmethod style-key :default [object] (get-in object [:data :object-type]))
(defmethod style-key :freehand [object] [:freehand (get-in object [:data :style :type])])

(defn save-default-style
  "Saves the style of `objects` as the board's default for their kind.
  Original: P0d.
  TODO(port): only for users who can write the board (HN)."
  [db objects]
  (let [board-id (:parent-id (first objects))]
    (if (and board-id (flow/sub db :items.state/item board-id))
      (-> (ops/update-item db board-id update-in [:data :default-style] merge
                           (into {} (for [o objects]
                                      [(style-key o) {:rect (get-in o [:data :rect]) :style (get-in o [:data :style])}])))
          (copy-default-style-to-woc {:file-id board-id}))
      db)))
