(ns common.table.insert.views.row
  "The plus strip under a table: pressed and let go it puts a row at the end,
  dragged down the table it puts as many as the pointer has gone row heights.
  Original: common.table.insert.views.row (drag-update-rows-start,
  drag-update-rows-finish, base-row-id)."
  (:require [board.table.model :as model]
            [board.table.ops :as ops]
            [board.table.select :as select]
            [common.table.cell.views.scroll :as scroll]
            [common.table.dims.views]
            [common.table.state.table :as table-state]
            [common.table.state.undo]
            [uni.flow :as flow]))

(defn drag-update-rows-start
  "The strip of table `table-id` is pressed."
  [db table-id]
  (assoc db ::dragging table-id))

(flow/reg-event ::drag-update-rows-start drag-update-rows-start)

(defn base-row-height
  "How high a row the strip adds is: the last one's."
  [table]
  (let [{:keys [rows]} (:data table)]
    (or (get-in rows [(last (model/ordered-ids rows :y)) :height]) model/cell-height)))

(defn drag-update-rows-finish
  "The strip is let go `delta-y` (board pixels) from where it was pressed: that
  many rows of the base height are at the end of the table, at least one, the
  first of them with the focus."
  [db vk table-id delta-y]
  (let [table (table-state/table db table-id)
        n (max 1 (js/Math.round (/ delta-y (base-row-height table))))
        at (count (get-in table [:data :rows]))
        db (reduce #(ops/insert-row* %1 table-id (+ at %2)) (dissoc db ::dragging) (range n))
        table (table-state/table db table-id)
        [row-ids col-ids] (model/dims table)
        rect (model/cell-rect table (nth row-ids at) (first col-ids))]
    (-> (select/select db table-id [at 0] [at 0] :cells)
        (cond-> (not (:to-local vk)) (scroll/scroll-rect-into-view vk rect))
        (flow/call-event :common.table.dims.views/refresh-dims table-id)
        (flow/call-event :common.table.state.undo/reg-checkpoint :undo/add-table-row))))

(flow/reg-event ::drag-update-rows-finish drag-update-rows-finish)
