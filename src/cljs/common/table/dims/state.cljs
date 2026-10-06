(ns common.table.dims.state
  "Resizing a table's column by the line after it: the column and its width as
  the pointer pulls, shown on the table's render copy, saved at the end.
  Original: common.table.dims.state (start-resizing, update-resizing,
  stop-resizing) with common.table.resize.state/resize (main.js:500671)."
  (:require [board.object.state.transient :as transient]
            [board.placeholder.state :as placeholder]
            [board.object.render :as render]
            [board.pointer.state.busy]
            [board.table.ops :as ops]
            [board.object.state.upd :as upd]
            [board.undo.state :as undo]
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
  "The column being resized is `width` wide (with `lock?`, shift, the table
  keeps its size): the table's render copy shows it."
  [db width lock?]
  (if-let [{:keys [id col-id] :as r} (::resizing db)]
    (let [table (ops/resized (items/get-item db id) col-id width lock?)]
      (-> (assoc db ::resizing (assoc r :to width :lock? lock?))
          (transient/upsert (render/render-object table (placeholder/render-context db (:parent-id table))))))
    db))

(defn stop-resizing
  "Saves the resized column."
  [db]
  (if-let [{:keys [id col-id to lock? width]} (::resizing db)]
    (let [db (dissoc db ::resizing)]
      (if (and to (not= (max ops/min-column-width to) width))
        (-> (upd/update-object db (ops/resized (items/get-item db id) col-id to lock?))
            (ops/rendered id)
            (undo/reg-checkpoint :operation :undo/resize-table-columns))
        (transient/upsert db (items/get-item db id))))
    db))

(flow/reg-event ::start-resizing start-resizing)
(flow/reg-event ::update-resizing update-resizing)
(flow/reg-event ::stop-resizing stop-resizing)
