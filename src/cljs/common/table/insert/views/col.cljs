(ns common.table.insert.views.col
  "The plus strip at the right of a table: pressed and let go it puts a column
  at the end, dragged along the table it puts as many as the pointer has gone
  column widths. Original: common.table.insert.views.col (drag-update-cols-start
  z3j, drag-update-cols-finish, base-col-width; main.js:387117)."
  (:require [board.table.model :as model]
            [board.table.ops :as ops]
            [board.table.select :as select]
            [common.table.cell.views.scroll :as scroll]
            [common.table.dims.views]
            [common.table.state.table :as table-state]
            [common.table.state.undo]
            [uni.flow :as flow]))

(defn drag-update-cols-start
  "The strip of table `table-id` is pressed."
  [db table-id]
  (assoc db ::dragging table-id))

(flow/reg-event ::drag-update-cols-start drag-update-cols-start)

(defn base-col-width
  "How wide a column the strip adds is: the last one's."
  [table]
  (let [{:keys [cols]} (:data table)]
    (or (get-in cols [(last (model/ordered-ids cols :x)) :width]) model/column-width)))

(defn drag-update-cols-finish
  "The strip is let go `delta-x` (board pixels) from where it was pressed: that
  many columns of the base width are at the end of the table, at least one, the
  first of them with the focus."
  [db vk table-id delta-x]
  (let [table (table-state/table db table-id)
        n (max 1 (js/Math.round (/ delta-x (base-col-width table))))
        at (count (get-in table [:data :cols]))
        db (reduce #(ops/insert-column* %1 table-id (+ at %2)) (dissoc db ::dragging) (range n))
        table (table-state/table db table-id)
        [row-ids col-ids] (model/dims table)
        rect (model/cell-rect table (first row-ids) (nth col-ids at))]
    (-> (select/select db table-id [0 at] [0 at] :cells)
        (cond-> (not (:to-local vk)) (scroll/scroll-rect-into-view vk rect))
        (flow/call-event :common.table.dims.views/refresh-dims table-id)
        (flow/call-event :common.table.state.undo/reg-checkpoint :undo/add-table-column))))

(flow/reg-event ::drag-update-cols-finish drag-update-cols-finish)
