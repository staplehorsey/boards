(ns common.table.selection.state
  "Which cells of a table are selected, and whether the pointer is down on them,
  which a drag over them takes in. The selection of table `id` is kept in the
  db (board.table.model/selection-key) as {:anchor :focus :kind}: the cell the
  selection began at, the one it has reached (the focus cell; [row-index
  col-index]) and what the grips took in (:cells, :rows or :cols). A table with
  no selection has no cell focused. Original: common.table.selection.state
  (set-select-cell-mouse-pressed Exl/hgf, unfocus-cells Kzk/Hff, select-table
  e5j/Iff, set-focus-cell-id and move-anchor-focus; main.js:254055-254135)."
  (:require [board.table.model :as model]
            [common.reactions.state.emoji]
            [common.table.state.table :as table-state]
            [uni.flow :as flow]))

(flow/reg-event ::set-select-cell-mouse-pressed
                (fn [db pressed?] (assoc db ::select-cell-mouse-pressed? pressed?)))

(flow/reg-sub ::select-cell-mouse-pressed? (fn [db] (boolean (::select-cell-mouse-pressed? db))))

(defn selection [db table-id] (get-in db [model/selection-key table-id]))

(flow/reg-sub ::selection (fn [db table-id] (selection db table-id)))

(defn focus-cell
  "Selects the cells from `anchor` to `focus` ([row-index col-index]) of table
  `table-id`; `kind` is :cells, :rows or :cols. Original: oZ/Def (the anchor
  and focus cell ids, eZ and dZ, of the table's state)."
  [db table-id anchor focus kind]
  (assoc-in db [model/selection-key table-id] {:anchor anchor :focus focus :kind kind}))

(defn single-cell
  "[row-id col-id] of the cell that is the only one selected in table
  `table-id`, else nil. Original: single-cell-selected?."
  [db table-id]
  (let [{:keys [anchor focus kind]} (selection db table-id)]
    (when (and (= :cells kind) (= anchor focus))
      (let [[row-ids col-ids] (model/dims (table-state/table db table-id))
            [r c] focus]
        (when (and (< -1 r (count row-ids)) (< -1 c (count col-ids)))
          [(nth row-ids r) (nth col-ids c)])))))

(defn unfocus-cells
  "No cell of table `table-id` is selected, the table still is. Original: Hff
  (the focus cell id set to nil)."
  [db table-id]
  (update db model/selection-key dissoc table-id))

(flow/reg-event ::unfocus-cells unfocus-cells)

(defn select-table
  "The table is selected as a whole: no cell of it is. Original: Iff (the cells
  are unfocused, Hff, and the table, JCc of its state, is selected again)."
  [db table-id]
  (-> (update db model/selection-key dissoc table-id)
      (flow/call-event :common.reactions.state.emoji/load-emojis)))

(flow/reg-event ::select-table select-table)

(defn- anchor-focus-ids
  "Selects the columns (or rows) from `anchor-id` to `focus-id` of table
  `table-id`: every cell of them."
  [db table-id kind anchor-id focus-id]
  (let [[row-ids col-ids] (model/dims (table-state/table db table-id))
        ids (if (= :cols kind) col-ids row-ids)
        a (model/index-of ids anchor-id)
        f (model/index-of ids focus-id)
        n (if (= :cols kind) (count row-ids) (count col-ids))]
    (if (and a f)
      (if (= :cols kind)
        (focus-cell db table-id [0 a] [(dec n) f] :cols)
        (focus-cell db table-id [a 0] [f (dec n)] :rows))
      db)))

(defn set-focus-anchor-col-id
  "The columns from `anchor-col-id` to `focus-col-id` are selected (a press on
  a column's grip, shift taking in those between). Original:
  set-focus-anchor-col-id (WDl)."
  [db table-id anchor-col-id focus-col-id]
  (anchor-focus-ids db table-id :cols anchor-col-id focus-col-id))

(flow/reg-event ::set-focus-anchor-col-id set-focus-anchor-col-id)

(defn set-focus-anchor-row-id
  "The rows from `anchor-row-id` to `focus-row-id` are selected. Original:
  set-focus-anchor-row-id (tnk)."
  [db table-id anchor-row-id focus-row-id]
  (anchor-focus-ids db table-id :rows anchor-row-id focus-row-id))

(flow/reg-event ::set-focus-anchor-row-id set-focus-anchor-row-id)
