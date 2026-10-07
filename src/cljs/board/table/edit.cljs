(ns board.table.edit
  "Editing the text of a table's cells. A cell is edited as the table object
  with that cell's blocks as its :content (and :edit-cell naming the cell),
  which the editor draws over the cell; each save of the table writes the
  blocks into the cell's row item, and the row grows with its text.
  Original: the table's cell editing (board.table.* with the :tb-row cells;
  the editor's blocks are those of the cell). Selecting cells is
  board.table.select, formatting them board.table.format."
  (:require [board.canvas.events :as events]
            [board.editor.plugins :as editor-plugins]
            [board.editor.state :as editor-state]
            [board.editor.views :as editor-views]
            [board.input.state :as input]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.table.format :as format]
            [board.table.model :as model]
            [board.table.render :as table-render]
            [board.text.layout :as layout]
            [board.viewport.state :as viewport]
            [common.table.editor.state]
            [red.hooks :as hooks]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(defn- item [db file-id id] (get-in db [:items file-id :woc :items id]))

(defn- finish-cell
  "The cell `table` was editing, if any, takes the marks of its column and row."
  [db file-id table-id]
  (let [table (item db file-id table-id)
        [row-id col-id] (get-in table [:data :edit-cell])]
    (if row-id (format/apply-cell-marks db table row-id col-id) db)))

(defn start-edit
  "Starts editing the cell of row `row-id` and column `col-id` of table
  `table-id`."
  [db vk table-id row-id col-id & {:keys [click-pos]}]
  (let [file-id (:file-id vk)
        db (finish-cell db file-id table-id)
        table (item db file-id table-id)
        blocks (or (table-render/row-cells (item db file-id row-id) col-id)
                   {col-id {:tag :p :idx (str-index/key-between nil nil) :content []}})
        table (-> table
                  (update :data assoc :edit-cell [row-id col-id] :content blocks)
                  (render/render-object (placeholder/render-context db file-id)))]
    ;; The cell being edited is the selected one.
    (let [[row-ids col-ids] (model/dims table)
          at [(model/index-of row-ids row-id) (model/index-of col-ids col-id)]]
      (-> (upd/update-object db table)
          (assoc-in [model/selection-key table-id] {:anchor at :focus at :kind :cells})
          (input/set-input-object-id table-id vk :force? true :click-pos click-pos)))))

(flow/reg-event ::start-edit start-edit)

;; A click into the cell whose editor is ready puts that cell in input mode.
;; Original: set-input-cell-id (P3k).
(flow/reg-event :common.table.editor.state/set-input-cell-id
                (fn [db table-id [row-id col-id] vk click-pos]
                  (start-edit db vk table-id row-id col-id :click-pos click-pos)))

(defn edit-first-cell
  "Enter on a selected table: edits the cell last edited, else the first
  below the header."
  [db vk table-id]
  (let [table (item db (:file-id vk) table-id)
        [row-id col-id] (or (get-in db [::last-edit table-id])
                            (let [{:keys [cols rows]} (:data table)
                                  row-ids (model/ordered-ids rows :y)]
                              [(or (second row-ids) (first row-ids)) (first (model/ordered-ids cols :x))]))]
    (start-edit db vk table-id row-id col-id)))

(flow/reg-event ::edit-first-cell edit-first-cell)

(defn move-cell
  "Edits the cell `step` cells on from the one being edited. The Tab key
  (common.table.selection.views/move-anchor-focus) does this."
  [db vk table-id step]
  (let [table (item db (:file-id vk) table-id)
        cell (get-in table [:data :edit-cell])]
    (if-let [[row-id col-id] (when cell (model/next-cell table cell step))]
      (start-edit db vk table-id row-id col-id)
      db)))

;; Each save of the table while a cell is edited writes the cell's blocks and
;; its row's height to the row item.
(hooks/add-hook :board.object.state.upd/did-modify-object-hook ::save-cell
                (fn [db {:keys [parent-id] :as object} & _]
                  (let [{:keys [object-type edit-cell content rows]} (:data object)]
                    (if (and (= :fresh-table object-type) edit-cell)
                      (let [[row-id col-id] edit-cell
                            row (item db parent-id row-id)
                            stored (get-in row [:data :cells col-id :blocks])
                            text? (some (comp seq layout/block-text) (vals content))]
                        (if (and row (not= stored content) (or stored text?))
                          (upd/update-object db (-> row
                                                    (assoc-in [:data :cells col-id] {:blocks content :marks #{}})
                                                    (assoc-in [:data :height] (get-in rows [row-id :height]))))
                          db))
                      db))))

;; When editing ends the table is as it was, and remembers the cell for Enter;
;; moving to another cell is not the end.
(defmethod editor-state/after-finish-editing :fresh-table [db {:keys [item-id parent-id]}]
  (if (flow/sub db :board.input.state/is-input-object-id? item-id nil)
    db
    (let [cell (get-in (item db parent-id item-id) [:data :edit-cell])]
      (cond-> (let [db (finish-cell db parent-id item-id)]
                (upd/update-object-f db item-id
                                     (fn [o] (render/render-object (update o :data dissoc :edit-cell :content)
                                                                   (placeholder/render-context db parent-id)))))
        cell (assoc-in [::last-edit item-id] cell)))))

;; The editor is drawn over the cell.
(defmethod editor-views/editor-rect :fresh-table [object]
  (let [[row-id col-id] (get-in object [:data :edit-cell])]
    (model/cell-rect object row-id col-id)))

(defmethod editor-views/text-style :fresh-table [object]
  (let [{:keys [font py] :as metrics} (table-render/cell-metrics object)
        [row-id col-id] (get-in object [:data :edit-cell])
        cell (some-> (item @flow/app-db (:parent-id object) row-id) (get-in [:data :cells col-id]))
        [left right] (table-render/cell-pads object cell metrics)]
    {:font-size font :align :left
     :padding {:top py :right right :bottom py :left left}}))

(defmethod editor-views/placeholder-text :fresh-table [_] nil)

;; The editor's plugin is the table's (RZ, common.table.editor.state/plugin), whose
;; keys (Tab, Escape) are in common.table.editor.plugin.
(defmethod editor-plugins/make-object-type-plugin :fresh-table [_] {:id :common.table.editor.state/plugin})

;; A double click on a cell edits it; a click is not enough.
(defmethod events/on-double-click :fresh-table [vk object ^js e]
  (let [db @flow/app-db
        pos (flow/sub db ::viewport/window->board-pos vk {:x (.-pageX e) :y (.-pageY e)})]
    (if-let [[row-id col-id] (model/cell-at object pos)]
      ;; (Entering input mode is no event of the original's.)
      (do (swap! flow/app-db start-edit vk (:item-id object) row-id col-id :click-pos pos)
          (.stopPropagation e))
      ((get-method events/on-double-click :default) vk object e))))

(defmethod events/mouse-inside-text-rect? :fresh-table [_ _ _] nil)
