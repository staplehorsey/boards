(ns common.table.head.state.deco
  "The events that set a table's head style. Original: common.table.head.state.deco
  (the table library the boards use for their tables)."
  (:require [board.table.style :as style]
            [uni.flow :as flow]))

(flow/reg-event ::set-style-decos style/set-head-deco)
