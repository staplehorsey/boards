(ns common.table.editor.state
  "The editor of a table's cell. The cell that has the focus has an editor of
  its own, ready for the keyboard (a context with the table's plugin, RZ);
  the cell is in input mode while text is typed into it, which Escape (the
  plugin's esc handler) leaves for the cell having the focus again, and once
  more for the table. Original: common.table.editor.state (enter-input-mode
  $mf, exit-input-mode fnf, ensure-marks Zlf, set-input-cell-id; main.js:
  255177, 255238, 467805).
  Here the board's text editor (board.editor.views) is the DOM of a cell in
  input mode only: the cell with the focus is drawn by the canvas, so its
  ready editor has no DOM, and its mount is the events the original's editor
  has on mounting (board.table.views/cell-editor)."
  (:require [board.input.state :as input]
            [board.table.format :as format]
            [board.table.model :as model]
            [common.reactions.state.emoji]
            [editor.selection.state]
            [items.state :as items]
            [uni.flow :as flow]))

(defn ready-cell
  "[row-id col-id] of the cell of table `table-id` whose editor is ready."
  [db table-id]
  (get-in db [::ready table-id]))

(flow/reg-sub ::ready-cell (fn [db table-id] (ready-cell db table-id)))
(flow/reg-sub ::editor-ready? (fn [db table-id] (some? (ready-cell db table-id))))

(defn set-ready-cell
  "The editor of cell [row-id col-id] of table `table-id` is ready (nil: none is)."
  [db table-id cell]
  (if cell (assoc-in db [::ready table-id] cell) (update db ::ready dissoc table-id)))

(defn ensure-marks
  "The cell takes the marks of its column and row, the header's bold, that its
  text did not get when it was made. Original: Zlf (the cell's editor, once it
  is ready, gets the marks its cell is missing: nGb on the nodes)."
  [db table-id row-id col-id]
  (if-let [table (items/get-item db table-id)]
    (format/apply-cell-marks db table row-id col-id)
    db))

(flow/reg-event ::ensure-marks ensure-marks)

(defn cell-rect
  "The board rect of the cell [row-id col-id] of table `table-id`."
  [db table-id [row-id col-id]]
  (some-> (items/get-item db table-id) (model/cell-rect row-id col-id)))

(defn exit-input-mode
  "The cell stops being in input mode: its editor is done with, the text is
  kept, and the cell has the focus again. Original: fnf (disengages the cell's
  editor, i8c, and clears the input cell id)."
  [db table-id]
  (if (flow/sub db ::input/is-input-object-id? table-id nil)
    (let [vk (get-in db [::input/root :viewport-key])
          [row-id col-id] (get-in (items/get-item db table-id) [:data :edit-cell])]
      (-> (input/unset-input-object-id db)
          ;; The cell's editor context is built again, which asks for the emojis the
          ;; full plugins want.
          (flow/call-event :common.reactions.state.emoji/load-emojis)
          ;; The cell stays in view.
          (as-> db (if-let [rect (and row-id (cell-rect db table-id [row-id col-id]))]
                     (flow/call-event db :editor.selection.state/scroll-to-cursor vk rect)
                     db))))
    db))

(flow/reg-event ::exit-input-mode exit-input-mode)

(flow/reg-sub ::input-cell
              ;; The cell in input mode, as [row-id col-id]. Original: input-cell-id.
              (fn [db table-id]
                (when (flow/sub db ::input/is-input-object-id? table-id nil)
                  (get-in (items/get-item db table-id) [:data :edit-cell]))))

(flow/reg-sub ::input? (fn [db table-id] (some? (flow/sub db ::input-cell table-id))))

(defn set-input-cell-id
  "Cell [row-id col-id] of table `table-id` is the one in input mode (nil: none).
  Original: set-input-cell-id (P3k)."
  [db table-id cell]
  (if cell (assoc-in db [::input-cell-id table-id] cell) (update db ::input-cell-id dissoc table-id)))

(flow/reg-event ::set-input-cell-id set-input-cell-id)
