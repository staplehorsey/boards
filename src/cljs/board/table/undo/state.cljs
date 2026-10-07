(ns board.table.undo.state
  "A table's undo. What was typed into a cell is a change of the table's row,
  a checkpoint of the board's undo of its own once the cell is left.
  Original: board.table.undo.state (reg-checkpoint qkf, reg-change vbf,
  table-undo tkf; main.js:466100-466140): the original keeps the cells' changes
  (cell-changes) and undoes them cell by cell; here the row items are the
  board's own, so the checkpoint closes what they changed."
  (:require [board.undo.state :as undo]
            [uni.flow :as flow]))

(defn reg-checkpoint
  "Closes the changes made in table `table-id`'s cells into a checkpoint; none
  made, none is."
  [db _table-id]
  (undo/reg-checkpoint db :operation :undo/edit-text))

(flow/reg-event ::reg-checkpoint reg-checkpoint)
