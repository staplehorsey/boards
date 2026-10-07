(ns common.table.cell.views.scroll
  "Bringing a cell into view. Original: common.table.cell.views.scroll
  (scroll-rect-into-view, scroll-cell-into-view): the original scrolls the
  table's own scroller, the board pans its viewport."
  (:require [editor.selection.state :as selection]
            [uni.flow :as flow]))

(defn scroll-rect-into-view
  "The viewport `vk` pans for the board rect `rect` of a table's cells to be in view."
  [db vk rect]
  (selection/scroll-to-cursor db vk rect))

(flow/reg-event ::scroll-rect-into-view scroll-rect-into-view)
