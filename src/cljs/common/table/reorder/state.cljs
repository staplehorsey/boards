(ns common.table.reorder.state
  "Taking up the grips of columns or rows and dropping them elsewhere: the
  ids taken up, the place the pointer is over, and the drop. Original:
  common.table.reorder.state (set-dragged-ids, set-drop-target-from-window-coords,
  drag-end; get-drop-target, main.js:467850-467900)."
  (:require [board.pointer.state.busy]
            [board.table.model :as model]
            [board.table.ops :as ops]
            [common.table.state.table :as table-state]
            [common.table.state.undo]
            [uni.flow :as flow]))

(flow/reg-sub ::dragging? (fn [db] (boolean (::dnd db))))
(flow/reg-sub ::dnd (fn [db _vk id] (let [d (::dnd db)] (when (= id (:id d)) d))))
;; Dragging grips keeps the pointer busy (iof).
(flow/reg-multi-sub-input :board.pointer.state.busy/busy-operations ::tables-dnd [::dragging?])

(defn set-dragged-ids
  "The grips of `kind` (:cols or :rows) `ids` of table `id` are taken up."
  [db id kind ids]
  (assoc db ::dnd {:id id :kind kind :ids ids}))

(flow/reg-event ::set-dragged-ids set-dragged-ids)

(defn set-drop-target-from-window-coords
  "The pointer is over board point `pos` with the grips taken up."
  [db pos]
  (if-let [d (::dnd db)]
    (assoc-in db [::dnd :target] (model/drop-target (table-state/table db (:id d)) d pos))
    db))

(flow/reg-event ::set-drop-target-from-window-coords set-drop-target-from-window-coords)

(defn drag-end
  "Drops the grips where they were taken to."
  [db]
  (if-let [{:keys [id kind ids target]} (::dnd db)]
    (let [db (dissoc db ::dnd)]
      (cond (nil? target) db
            ;; The move is undoable by the checkpoint that follows it.
            (= :cols kind) (-> (ops/move-columns* db id ids target)
                               (flow/dispatch-next :common.table.state.undo/reg-checkpoint :undo/reorder-table-columns))
            :else (-> (ops/move-rows* db id ids target)
                      (flow/dispatch-next :common.table.state.undo/reg-checkpoint :undo/reorder-table-rows))))
    db))

(flow/reg-event ::drag-end drag-end)
