(ns common.table.selection.state
  "Whether the pointer is down on a table's cells, which a drag over them
  takes in. Original: common.table.selection.state/set-select-cell-mouse-pressed."
  (:require [uni.flow :as flow]))

(flow/reg-event ::set-select-cell-mouse-pressed
                (fn [db pressed?] (assoc db ::select-cell-mouse-pressed? pressed?)))

(flow/reg-sub ::select-cell-mouse-pressed? (fn [db] (boolean (::select-cell-mouse-pressed? db))))
