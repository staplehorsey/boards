(ns board.table.format
  "Formatting the selected cells of a table: bold, italic and the other marks,
  the text's alignment, and the cell's own color and fill or outline. A cell
  keeps these with its text in its row item (:marks, :text-align, :color,
  :deco). The header's text is bold unless a cell says otherwise. Original:
  the table's cell formatting (aQi, gSi, xSi and TRi; main.js:335190-335530)."
  (:require [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.table.model :as model]
            [board.undo.state :as undo]
            [editor.core.model.nodes :as nodes]
            [items.state :as items]
            [uni.flow :as flow]))

(defn header-row?
  "Whether `row-id` is the header row of `table`."
  [db table row-id]
  (let [head (items/get-item db (get-in table [:data :head-id]))]
    (and (not= :hide (get-in head [:data :head-style :deco]))
         (= row-id (first (first (model/dims table)))))))

(defn cell-of [db row-id col-id]
  (get-in (items/get-item db row-id) [:data :cells col-id]))

(defn marks-of
  "The marks of the cell of `row-id` and `col-id`: its own, or the header's
  bold."
  [db table row-id col-id]
  (let [marks (:marks (cell-of db row-id col-id))]
    (cond (seq marks) marks
          (header-row? db table row-id) #{:b}
          :else #{})))

(defn- mark-leaves
  "`blocks` with `mark` on (or off) each run of their text."
  [blocks mark on?]
  (into {}
        (map (fn [[id block]]
               [id (update block :content
                           (fn [content]
                             (nodes/build
                              (map (fn [leaf]
                                     (update leaf :marks
                                             (fn [marks]
                                               (let [others (filterv #(not= mark (nodes/mark-key %)) marks)]
                                                 (if on? (into [mark] others) others)))))
                                   (nodes/leaves content)))))]))
        blocks))

(defn- rendered [db id]
  (upd/update-object-f db id (fn [o] (render/render-object o (placeholder/render-context db (:parent-id o))))))

(defn- update-cells
  "`f` applied to each selected cell (a map, empty if the cell has none yet)
  of table `id`, written to its row, then the table drawn again."
  [db id f]
  (let [table (items/get-item db id)
        sel (get-in db [model/selection-key id])
        {:keys [rows cols]} (model/selected-ids table sel)
        db (reduce (fn [db row-id]
                     (let [row (items/get-item db row-id)]
                       (upd/update-object db (reduce (fn [row col-id]
                                                       (update-in row [:data :cells col-id]
                                                                  #(f row-id col-id (or % {}))))
                                                     row cols))))
                   db rows)]
    (rendered db id)))

(flow/reg-event ::set-cell-style
                ;; A style of the selected cells: :text-align, :color or :deco; nil clears it.
                (fn [db id k v]
                  (-> (update-cells db id (fn [_ _ cell] (if (nil? v) (dissoc cell k) (assoc cell k v))))
                      (undo/reg-checkpoint :operation :undo/set-table-cell-style))))

(defn cells-of
  "The cells (maps, empty where there are none yet) the table `id`'s selection covers."
  [db id]
  (let [table (items/get-item db id)
        sel (get-in db [model/selection-key id])
        {:keys [rows cols]} (when sel (model/selected-ids table sel))]
    (for [r rows c cols] (get-in (items/get-item db r) [:data :cells c] {}))))

(flow/reg-event ::set-cell-icon
                ;; The icon of the selected cells; the cells that do not all sit it on the
                ;; same side get it on the left. Original: the pick of the cell bar's icon button (BSi).
                (fn [db id icon-name]
                  (let [placements (map :icon-placement (cells-of db id))
                        same? (and (seq placements) (every? some? placements) (apply = placements))]
                    (-> (update-cells db id (fn [_ _ cell]
                                              (cond-> (assoc cell :icon-name icon-name)
                                                (not same?) (assoc :icon-placement :left))))
                        (undo/reg-checkpoint :operation :undo/set-icon)))))

(flow/reg-event ::set-cell-icon-placement
                (fn [db id placement]
                  (-> (update-cells db id (fn [_ _ cell] (assoc cell :icon-placement placement)))
                      (undo/reg-checkpoint :operation :undo/set-icon-placement))))

(flow/reg-event ::remove-cell-icon
                (fn [db id]
                  (-> (update-cells db id (fn [_ _ cell] (dissoc cell :icon-name)))
                      (undo/reg-checkpoint :operation :undo/remove-icon))))

(defn marked?
  "Whether every selected cell of table `id` has `mark`."
  [db id mark]
  (let [table (items/get-item db id)
        sel (get-in db [model/selection-key id])]
    (when sel
      (let [{:keys [rows cols]} (model/selected-ids table sel)]
        (every? (fn [[r c]] (contains? (marks-of db table r c) mark))
                (for [r rows c cols] [r c]))))))

(flow/reg-event ::toggle-mark
                ;; The mark on all of the selected cells' text, or off it when every cell has it.
                (fn [db id mark]
                  (let [on? (not (marked? db id mark))
                        table (items/get-item db id)]
                    (-> (update-cells db id (fn [row-id col-id cell]
                                              (let [marks (or (:marks cell) (marks-of db table row-id col-id))]
                                                (cond-> (assoc cell :marks ((if on? conj disj) marks mark))
                                                  (:blocks cell) (update :blocks mark-leaves mark on?)))))
                        (undo/reg-checkpoint :operation :undo/toggle-mark)))))

(defn apply-cell-marks
  "The text just typed in the cell of `row-id` and `col-id` takes the marks
  of the cell (the header's bold)."
  [db table row-id col-id]
  (let [marks (marks-of db table row-id col-id)
        row (items/get-item db row-id)
        cell (get-in row [:data :cells col-id])]
    (if (and cell (seq marks) (some #(seq (nodes/text (:content %))) (vals (:blocks cell))))
      (upd/update-object db (update-in row [:data :cells col-id]
                                       (fn [cell] (-> (reduce #(update %1 :blocks mark-leaves %2 true) cell marks)
                                                      (assoc :marks marks)))))
      db)))
