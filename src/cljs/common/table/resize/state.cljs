(ns common.table.resize.state
  "Pulling a column's line: `resize` shows the column at the width the pointer
  gave it (on the table's render copy), `track-resize-changes` keeps the
  result when the pointer lets go. Original: common.table.resize.state/resize
  and track-resize-changes (main.js:500671), driven by
  common.table.dims.state (start-resizing, update-resizing, stop-resizing)
  and the board's plugin (board.table.state/on-resize-start,
  on-resize-finish)."
  (:require [board.object.render :as render]
            [board.object.state.transient :as transient]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.table.ops :as ops]
            [common.table.dims.state :as dims]
            [common.table.state.table :as table-state]
            [items.state :as items]
            [page.table.ops :as doc-ops]
            [uni.flow :as flow]))

(defn resize
  "The table shows the column being resized at the width it has been given."
  [db]
  (if-let [{:keys [id col-id to lock?]} (::dims/resizing db)]
    (cond
      (nil? to) db
      ;; A doc's table is drawn from its head: the column is resized there.
      (table-state/doc-table? db id) (doc-ops/resize-column db id col-id to lock?)
      :else
      (let [table (ops/resized (items/get-item db id) col-id to lock?)]
        (transient/upsert db (render/render-object table (placeholder/render-context db (:parent-id table))))))
    db))

(defn track-resize-changes
  "Saves the resized column, when the pointer gave it another width."
  [db]
  (if-let [{:keys [id col-id to lock? width] :as r} (::dims/resizing db)]
    (if (and to (not= (max ops/min-column-width to) width))
      (-> (cond-> db
            (not (table-state/doc-table? db id))
            (-> (upd/update-object (ops/resized (items/get-item db id) col-id to lock?))
                (ops/rendered id)))
          (assoc-in [::dims/resizing :changed?] true))
      (assoc-in db [::dims/resizing :changed?] (boolean (:changed? r))))
    db))

(flow/reg-event ::resize resize)
(flow/reg-event ::track-resize-changes track-resize-changes)
