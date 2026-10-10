(ns page.table.state
  "A table in a doc: which one has the cursor and in which of its cells, and what
  typing into a cell writes. The cell that has the focus is the table's single
  selected cell (common.table.selection.state keeps the selection by the table's
  head id); the table is selected as a whole when it is active with no cell
  selected. A cell is in input mode while text is typed into it. Original:
  page.table.state (table-active?, select-default-cell) and the cell editors of
  common.table.editor.state."
  (:require [board.object.state.upd :as upd]
            [board.table.undo.state :as undo-state]
            [board.table.format :as format]
            [board.table.model :as table-model]
            [clojure.string :as str]
            [common.table.selection.state :as selection]
            [common.table.state.table :as table-state]
            [editor.core.model.nodes :as nodes]
            [items.state :as items]
            [page.table.model :as model]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

;; ---------------------------------------------------------------------------
;; The table with the cursor

(flow/reg-sub ::active (fn [db] (::active db)))

(flow/reg-sub ::active? (fn [db id] (= id (::active db))))

(flow/reg-sub ::input?
              ;; Whether a cell of table `id` is being typed into.
              (fn [db id] (= id (::input db))))

(defn active [db] (::active db))

(defn- end-input
  "The cell being typed in is let go of: what was typed in it is an undo step."
  [db]
  (if-let [id (::input db)]
    (-> (undo-state/reg-checkpoint db id) (dissoc ::input))
    db))

(defn- set-active [db id]
  (assoc (cond-> db (not= id (::active db)) end-input) ::active id))

(defn- clamped
  "Selection `sel` of table `id` with its cells in the table (rows or columns
  may have gone, as undo takes them out)."
  [db id sel]
  (when sel
    (let [[row-ids col-ids] (table-model/dims (table-state/table db id))
          clamp (fn [[r c]] [(max 0 (min r (dec (count row-ids)))) (max 0 (min c (dec (count col-ids))))])]
      (when (and (seq row-ids) (seq col-ids))
        (-> sel (update :anchor clamp) (update :focus clamp))))))

(flow/reg-sub ::selection
              ;; The selected cells of table `id` while it is the active one.
              (fn [db id] (when (= id (::active db)) (clamped db id (selection/selection db id)))))

(defn first-cell
  "[row-id col-id] of the first cell of table `id`."
  [db id]
  (let [[row-ids col-ids] (table-model/dims (table-state/table db id))]
    [(first row-ids) (first col-ids)]))

(defn focus-cell
  "Table `id` is active with the cell [row-id col-id] focused, in input mode
  when `input?`."
  [db id [row-id col-id] input?]
  (let [[row-ids col-ids] (table-model/dims (table-state/table db id))
        at [(table-model/index-of row-ids row-id) (table-model/index-of col-ids col-id)]]
    (-> (end-input db)
        (set-active id)
        (selection/focus-cell id at at :cells)
        (cond-> input? (assoc ::input id)))))

(defn select-table
  "Table `id` is active as a whole: no cell is focused. Original: select-table."
  [db id]
  (-> (end-input db)
      (set-active id)
      (selection/unfocus-cells id)))

(defn deactivate
  "No table has the cursor."
  [db]
  (if-let [id (::active db)]
    (-> (end-input db) (selection/unfocus-cells id) (dissoc ::active))
    db))

(flow/reg-event ::focus-cell (fn [db id cell input?] (focus-cell db id cell input?)))
(flow/reg-event ::select-table select-table)
(flow/reg-event ::deactivate deactivate)

(defn leave-input
  "The cell stops being typed into: it has the focus still."
  [db id]
  (cond-> db (= id (::input db)) end-input))

(flow/reg-event ::leave-input leave-input)

(declare focused-cell)

(defn press-cell
  "A press on the cell [row-id col-id] of table `id`: it is focused (with
  `shift?` the selection reaches to it from where it began); a press on the
  focused cell starts its input."
  [db id [row-id col-id :as cell] shift?]
  (let [[row-ids col-ids] (table-model/dims (table-state/table db id))
        at [(table-model/index-of row-ids row-id) (table-model/index-of col-ids col-id)]
        sel (when (= id (::active db)) (selection/selection db id))]
    (cond
      (and shift? sel) (-> (end-input db)
                           (set-active id)
                           (selection/focus-cell id (:anchor sel) at :cells))
      (and (= cell (focused-cell db id)) (= id (::active db))) (assoc db ::input id)
      :else (focus-cell db id cell false))))

(flow/reg-event ::press-cell press-cell)

(defn extend-to
  "A drag from the cell pressed has reached the cell [row-id col-id]: the
  selection takes in the cells between."
  [db id [row-id col-id]]
  (let [[row-ids col-ids] (table-model/dims (table-state/table db id))
        sel (selection/selection db id)
        at [(table-model/index-of row-ids row-id) (table-model/index-of col-ids col-id)]]
    (if (and sel (not= at (:focus sel)))
      (-> (end-input db) (selection/focus-cell id (:anchor sel) at :cells))
      db)))

(flow/reg-event ::extend-to extend-to)

(defn start-input
  "Text is typed into the focused cell of table `id`."
  [db id]
  (assoc db ::input id))

(flow/reg-event ::start-input start-input)

;; ---------------------------------------------------------------------------
;; Moving from cell to cell

(defn focused-cell
  "[row-id col-id] of the focused cell of table `id`, or nil."
  [db id]
  (selection/single-cell db id))

(flow/reg-sub ::focused-cell (fn [db id] (focused-cell db id)))

(defn move-focus
  "The cell `step` cells on (1, or -1 for the one before) in reading order of the
  focused one has the focus (the cell, not its text: typing starts its input); at either end of
  the table it stays. Original: move-anchor-focus (Tab, shift-Tab), which the reference shows
  outlining the next cell."
  [db id step]
  (let [table (table-state/table db id)]
    (if-let [cell (focused-cell db id)]
      (if-let [next (table-model/next-cell table cell step)]
        (focus-cell db id next false)
        db)
      db)))

(flow/reg-event ::move-focus move-focus)

(defn move-by-arrow
  "The cell above, below, left or right of the focused one has the focus."
  [db id direction]
  (let [table (table-state/table db id)
        [row-ids col-ids] (table-model/dims table)]
    (if-let [[r c] (some-> (focused-cell db id) (as-> [row col] [(table-model/index-of row-ids row) (table-model/index-of col-ids col)]))]
      (let [[r c] (case direction :up [(dec r) c] :down [(inc r) c] :left [r (dec c)] :right [r (inc c)])]
        (if (and (< -1 r (count row-ids)) (< -1 c (count col-ids)))
          (focus-cell db id [(nth row-ids r) (nth col-ids c)] false)
          db))
      db)))

(flow/reg-event ::move-by-arrow move-by-arrow)

;; ---------------------------------------------------------------------------
;; Cell text

(defn cell-text
  "The text of a cell (a map {:blocks {id block}}): its blocks' lines."
  [cell]
  (->> (:blocks cell)
       (sort-by (comp str :idx val))
       (map (comp nodes/text :content val))
       (str/join "\n")))

(defn- blocks-of
  "The blocks of a cell that has `text`: a paragraph per line, the first keeping
  the id of the first block it had (a new cell's is its column's)."
  [col-id old-blocks text]
  (let [old (sort-by (comp str :idx val) old-blocks)
        lines (str/split text #"\n" -1)]
    (second
     (reduce (fn [[prev-idx blocks] [i line]]
               (let [[id block] (nth old i nil)
                     id (or id (if (zero? i) col-id (random-uuid)))
                     idx (or (:idx block) (if prev-idx (str-index/key-between prev-idx nil) (str-index/with-site "12")))]
                 [idx (assoc blocks id {:tag :p :idx idx :content (if (seq line) [line] [])})]))
             [nil {}] (map-indexed vector lines)))))

(defn set-cell-text
  "Row `row-id` of table `id` has `text` in its cell of column `col-id`: its
  blocks are the text's lines, and the cell keeps its marks."
  [db row-id col-id text]
  (let [row (items/get-item db row-id)
        cell (get-in row [:data :cells col-id])]
    (if (= text (cell-text cell))
      db
      (-> (upd/update-object
           db (assoc-in row [:data :cells col-id]
                        (-> (or cell {})
                            (assoc :blocks (blocks-of col-id (:blocks cell) text))
                            (update :marks #(or % #{})))))
          ;; The text takes the marks of the cell (the header's bold).
          (as-> db (format/apply-cell-marks db (table-state/table db (get-in row [:data :head-id])) row-id col-id))))))

(flow/reg-event ::set-cell-text set-cell-text)

(defn set-row-height
  "Row `row-id` was measured `height` high."
  [db row-id height]
  (let [row (items/get-item db row-id)]
    (if (and row (not= height (model/row-height row)))
      (upd/update-object db (assoc-in row [:data :height] height))
      db)))

(flow/reg-event ::set-row-height set-row-height)

(defn type-into
  "The character `ch` is typed on the focused cell of table `id`: it starts
  its input with the character after the text it has."
  [db id ch]
  (if-let [[row-id col-id] (focused-cell db id)]
    (-> (set-cell-text db row-id col-id (str (cell-text (get-in (items/get-item db row-id) [:data :cells col-id])) ch))
        (assoc ::input id))
    db))

(flow/reg-event ::type-into type-into)

;; ---------------------------------------------------------------------------
;; The table as a block of the page: its indent and quote level

(flow/reg-sub ::block (fn [db id] (get-in (items/get-item db id) [:data :block])))

(defn- update-block
  "The :block of table `id` (where it sits and how: :indent, :quote-level)
  changed by `f`, an undo step of its own."
  [db id f]
  (let [head (items/get-item db id)]
    (-> (upd/update-object db (update-in head [:data :block] f))
        (undo-state/reg-checkpoint id))))

(defn indent
  "Table `id` indented `step` levels more (or less)."
  [db id step]
  (update-block db id (fn [block]
                        (let [n (max 0 (min 8 (+ (:indent block 0) step)))]
                          (if (zero? n) (dissoc block :indent) (assoc block :indent n))))))

(defn set-quote-level
  "Table `id` quoted to `level` (0: not quoted)."
  [db id level]
  (update-block db id (fn [block] (if (pos? level) (assoc block :quote-level level) (dissoc block :quote-level)))))

(flow/reg-event ::indent indent)
(flow/reg-event ::set-quote-level set-quote-level)
