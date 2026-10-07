(ns common.table.dims.views
  "Measuring a table again: the height of each row is as its tallest cell needs
  (the text laid out at the column's width), and the table is as high as its
  rows. Original: common.table.dims.views/refresh-dims (W6, main.js:500777),
  which measures the table's DOM (its width, its scroller and its cells) and
  keeps the dims in the table's state; here the table's own render lays its
  cells out, so measuring is drawing the table again from its items. The rows
  scheduled by common.table.dims.state/schedule-refresh-row-height are done
  with."
  (:require [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [common.table.dims.state :as dims]
            [common.table.state.table :as table-state]
            [items.state :as items]
            [uni.flow :as flow]))

(defn refresh-dims
  "Table `table-id` drawn again from its items, when a row of it was scheduled
  and its rows come out another height; the scheduled rows are cleared."
  [db table-id]
  (let [table (items/get-item db table-id)
        pending (get-in db [::dims/pending-rows table-id])
        db (update db ::dims/pending-rows dissoc table-id)]
    (if (and table (seq pending) (not (table-state/doc-table? db table-id)) (not (:deleted table)) (not (get-in table [:data :adding?])))
      (let [drawn (render/render-object table (placeholder/render-context db (:parent-id table)))
            heights #(into {} (map (fn [[id r]] [id (:height r)])) (get-in % [:data :rows]))]
        (if (not= (heights table) (heights drawn))
          (upd/update-object db drawn)
          db))
      db)))

(flow/reg-event ::refresh-dims refresh-dims)
