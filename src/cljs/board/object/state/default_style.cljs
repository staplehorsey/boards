(ns board.object.state.default-style
  "Default object styles of a board. Original: L0d/M0d (main.js:232252-232260)."
  (:require [items.state]
            [uni.flow :as flow]))

(defn copy-default-style-to-woc
  "Copies the board's saved default style into its working copy."
  [db {:keys [file-id]}]
  (assoc-in db [:items file-id :woc :default-style]
            (get-in (flow/sub db :items.state/item file-id) [:data :default-style])))

(flow/reg-event ::copy-default-style-to-woc copy-default-style-to-woc)
