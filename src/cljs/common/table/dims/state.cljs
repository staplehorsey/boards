(ns common.table.dims.state
  "Resizing a table's column by the line after it: the column and its width as
  the pointer pulls, shown on the table's render copy, saved at the end.
  Original: common.table.dims.state (start-resizing, update-resizing,
  stop-resizing) with common.table.resize.state/resize (main.js:500671)."
  (:require [board.object.state.transient :as transient]
            [board.pointer.state.busy]
            [common.table.state.undo]
            [items.state :as items]
            [uni.flow :as flow]))

(flow/reg-sub ::resizing? (fn [db] (boolean (::resizing db))))
(flow/reg-sub ::resize-state (fn [db] (::resizing db)))
;; Resizing keeps the pointer busy (vhf).
(flow/reg-multi-sub-input :board.pointer.state.busy/busy-operations ::tables-resize [::resizing?])

(defn start-resizing
  "Column `col-id` of table `id` is taken by its line."
  [db id col-id]
  (let [table (items/get-item db id)]
    (assoc db ::resizing {:id id :col-id col-id :width (get-in table [:data :cols col-id :width])})))

(defn update-resizing
  "The column being resized is to be `width` wide (with `lock?`, shift, the
  table keeps its size); common.table.resize.state/resize shows it."
  [db width lock?]
  (if-let [r (::resizing db)]
    (assoc db ::resizing (assoc r :to width :lock? lock?))
    db))

(defn stop-resizing
  "The column is let go: what common.table.resize.state/track-resize-changes
  kept is undoable, and an unchanged table is shown as it was."
  [db]
  (if-let [{:keys [id changed?]} (::resizing db)]
    (let [db (dissoc db ::resizing)]
      (if changed?
        (flow/dispatch-next db :common.table.state.undo/reg-checkpoint :undo/resize-table-columns)
        (transient/upsert db (items/get-item db id))))
    db))

(flow/reg-event ::start-resizing start-resizing)
(flow/reg-event ::update-resizing update-resizing)
(flow/reg-event ::stop-resizing stop-resizing)
