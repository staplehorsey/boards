(ns common.table.state.undo
  "A table's undo checkpoint. Original: common.table.state.undo/reg-checkpoint."
  (:require [board.undo.state :as undo]
            [uni.flow :as flow]))

(flow/reg-event ::reg-checkpoint
                (fn [db operation] (undo/reg-checkpoint db :operation operation)))
