(ns common.table.selection.views
  "Moving the selection of a table's cells from the keyboard. Original:
  common.table.selection.views (move-focus ZRm/vNi, move-anchor-focus kgk/wNi;
  main.js:500040-500054): each calls the selection state's move-focus (Vff) or
  move-anchor-focus (Xff) and then scrolls the focus cell into view (V6)."
  (:require [board.input.state :as input]
            [board.table.edit :as edit]
            [board.table.model :as model]
            [common.table.selection.state :as selection-state]
            [common.table.state.table :as table-state]
            [editor.selection.state]
            [uni.flow :as flow]))

(defn scroll-focus-into-view
  "The viewport pans for the cell with the focus to be in view. Original:
  common.table.selection.views/scroll-focus-into-view (V6)."
  [db vk table-id row-id col-id]
  (if-let [rect (some-> (table-state/table db table-id) (model/cell-rect row-id col-id))]
    (flow/call-event db :editor.selection.state/scroll-to-cursor vk rect)
    db))

(defn move-anchor-focus
  "The selection moves to the cell `direction` (:next, :prev) of the one the
  focus is in, as one cell: Tab and shift-Tab. In input mode the cell moved to
  is in input mode, past the last cell (or before the first) it stays where it
  is. Original: Xff (the focus moved by Vff, the anchor put on it by Gef)."
  [db table-id direction]
  (let [table (table-state/table db table-id)
        vk (get-in db [::input/root :viewport-key])
        input? (some? vk)
        cell (or (get-in table [:data :edit-cell]) (selection-state/single-cell db table-id))
        step (case direction :next 1 :prev -1)]
    (if-let [[row-id col-id] (when cell (model/next-cell table cell step))]
      (-> (if input?
            (edit/start-edit db vk table-id row-id col-id)
            (let [[row-ids col-ids] (model/dims table)
                  at [(model/index-of row-ids row-id) (model/index-of col-ids col-id)]]
              (selection-state/focus-cell db table-id at at :cells)))
          (scroll-focus-into-view vk table-id row-id col-id))
      db)))

(flow/reg-event ::move-anchor-focus move-anchor-focus)
