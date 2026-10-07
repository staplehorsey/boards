(ns common.table.state.ops
  "What the table's bar does to the selected cells. Original:
  common.table.state.ops/update-selected-cells (main.js, the cell formatting of
  aQi, gSi, xSi and TRi): `f` is applied to each selected cell, and the bar
  follows it with common.table.state.undo/reg-checkpoint."
  (:require [board.table.format :as format]
            [common.table.state.undo]
            [uni.flow :as flow]))

(defn update-selected-cells
  "`f` (fn [row-id col-id cell] cell) applied to each cell selected in table
  `table-id`, the table drawn again."
  [db table-id f]
  (format/update-cells db table-id f))

(flow/reg-event ::update-selected-cells update-selected-cells)
