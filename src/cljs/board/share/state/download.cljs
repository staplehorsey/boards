(ns board.share.state.download
  "Opening the export dialog afresh. Original: board.share.state.download
  (reset-export-type, export-type)."
  (:require [board.share.state.core :as core]
            [uni.flow :as flow]))

(defn reset-export-type
  "Original: reset-export-type. Starts a new dialog on the board's export, with
  only the selection when something is selected."
  [db]
  (flow/dispatch-next (core/reset-export-type db) ::core/set-selection-only (boolean (seq (core/selected-ids db)))))

(flow/reg-event ::reset-export-type reset-export-type)
