(ns board.table.select
  "Which cells of a selected table are selected: one, a range, whole rows or
  whole columns. A press on a cell of the selected table selects it, shift or
  a drag takes in those between, the grips along the table select rows and
  columns, and Escape goes back to the table. Original: the table's cell
  selection (the table-selection-outline rects and the grips of
  common.table.*; main.js:335505-336210)."
  (:require [board.canvas.events :as events]
            [board.canvas.pointer.views :as pointer]
            [board.input.state]
            [board.selection.state :as selection]
            [board.selection.views.multiselect :as multiselect]
            [board.table.edit :as edit]
            [board.table.model :as model]
            [board.table.render :as table-render]
            [common.reactions.state.emoji]
            [editor.core.model.nodes :as nodes]
            [editor.core.state.hover]
            [editor.core.state.undo]
            [editor.selection.move]
            [editor.selection.state]
            [items.state :as items]
            [board.viewport.auto-pan.views :as auto-pan]
            [board.viewport.state :as viewport]
            [common.table.editor.plugin]
            [common.table.editor.state :as editor-state]
            [common.table.selection.state :as selection-state]
            [common.table.selection.views]
            [editor.core.state.focus]
            [uni.flow :as flow]))

(defn- table-of [db vk id] (get-in db [:items (:file-id vk) :woc :items id]))

(def dims model/dims)
(def bounds model/bounds)
(def selected-ids model/selected-ids)
(def all-selected? model/all-selected?)
(def rect model/selection-rect)

(flow/reg-sub ::selection
              ;; The selection of table `id` while it is the only thing selected.
              (fn [db vk id]
                (when (flow/sub db ::selection/selected-only-object-id? vk id)
                  (get-in db [model/selection-key id]))))

(defn select
  "Selects the cells from `anchor` to `focus` ([row-index col-index]) of table
  `id`; `kind` is :cells, :rows or :cols (what the grips took in)."
  [db id anchor focus kind]
  (selection-state/focus-cell db id anchor focus kind))

(flow/reg-event ::select select)

(defn clear [db id] (selection-state/unfocus-cells db id))

(flow/reg-event ::clear clear)

(flow/reg-sub ::active?
              ;; Whether a table with selected cells is the only thing selected.
              (fn [db vk]
                (let [ids (flow/sub db ::selection/selected-object-ids vk)]
                  (and (= 1 (count ids)) (some? (get-in db [model/selection-key (first ids)]))))))

(defn- cell-index
  "[row-index col-index] of the cell at board `pos` of table `id`, or nil."
  [table pos]
  (when-let [[row-id col-id] (model/cell-at table pos)]
    (let [[row-ids col-ids] (dims table)]
      [(model/index-of row-ids row-id) (model/index-of col-ids col-id)])))

(defn extend-selection
  "A drag over the cells of table `id` takes in those it has reached."
  [db vk id pos]
  (let [table (table-of db vk id)
        sel (get-in db [model/selection-key id])]
    (if-let [focus (and sel (cell-index table pos))]
      (assoc-in db [model/selection-key id :focus] focus)
      db)))

(defn- board-pos [vk ^js e]
  (flow/sub @flow/app-db ::viewport/window->board-pos vk {:x (.-pageX e) :y (.-pageY e)}))

(defn- quiet!
  "Applies `f` to the db without the event log: what the original does in
  the press handler of a cell is plain calls, not events."
  [f & args]
  (apply swap! flow/app-db f args))

(defn- in-selection? [{:keys [anchor focus kind]} cell]
  (when (= :cells kind)
    (let [{:keys [r0 r1 c0 c1]} (bounds {:anchor anchor :focus focus})
          [r c] cell]
      (and (<= r0 r r1) (<= c0 c c1)))))

(defn- press-cell!
  "A press on a cell of the selected table: it hands the pointer to a move of
  the selection, as any press on an object does (NOf: the auto-pan, and on
  release the finish of the move), while the cells the pointer is dragged over
  are taken in instead of the table moving. The mouse is pressed on the cells
  until it is released (common.table.selection.state/set-select-cell-mouse-pressed),
  which keeps the cell's editor from mounting meanwhile (TOi)."
  [vk id ^js e]
  (let [ctx {:viewport-key vk :moving-object-ids- (atom nil) :move-registered?- (atom false)}
        last-info (atom (multiselect/event-info e))
        done! (fn [] (flow/dispatch :common.table.selection.state/set-select-cell-mouse-pressed false))
        registered (pointer/register-operation!
                    vk :move e
                    {:move (fn [^js ev _]
                             (when (instance? js/Element (.-target ev))
                               (reset! last-info (multiselect/event-info ev))
                               (quiet! extend-selection vk id (board-pos vk ev))))
                     :key (fn [_ _])
                     :finish (fn [^js ev {:keys [reason]}]
                               (let [info (if (and ev (#{:release :lost-release :missed-release :press} reason))
                                            (multiselect/event-info ev)
                                            @last-info)]
                                 (flow/dispatch ::multiselect/move-finish ctx info reason)
                                 (done!)))
                     :cancel (fn [_ _] (done!))})]
    (if registered
      (flow/dispatch ::auto-pan/start vk)
      (done!))))

;; A press on the selected table: on a cell it selects the cell (shift takes in
;; the cells up to it) and a drag from it takes in more; on the cell whose editor
;; is ready it is the editor's own and the cell is in input mode; between the
;; cells it does nothing. The table is DOM in the original, which stops a press
;; on it from reaching the canvas (the scroller's onMouseDown, lr): the cells
;; draw over the canvas here, and a press on them comes through the table's
;; rect in the selection chrome (board.table.views).
(defn pressable?
  "Whether a press on table `object` is the table's own: it is the only thing
  selected."
  [vk object ^js e]
  (let [db @flow/app-db id (:item-id object)]
    (and (zero? (.-button e))
         (flow/sub db ::selection/selected-only-object-id? vk id))))

(defn- click-into-cell!
  "The press on the cell whose editor is ready: the editor puts the caret where
  the pointer is and the cell goes into input mode (set-input-cell-id), the
  events of the original's editor on that click."
  [vk id cell-ids pos]
  (let [[row-id col-id] cell-ids
        db @flow/app-db
        blocks (table-render/row-cells (items/get-item db row-id) col-id)
        block-id (ffirst (sort-by (comp str :idx val) blocks))
        text (apply str (map (comp nodes/text :content val) (sort-by (comp str :idx val) blocks)))]
    (flow/dispatch :editor.core.state.hover/set-hover-closest-block-id block-id)
    (flow/dispatch :editor.core.state.undo/reg-checkpoint vk id)
    (flow/dispatch :editor.selection.state/set-first-click-has-happened id false)
    (flow/dispatch :editor.selection.move/collapse-selection id pos)
    (flow/dispatch :editor.selection.state/start-drag-select id)
    (flow/dispatch :editor.core.state.focus/request-focus id)
    (flow/dispatch :common.table.editor.state/set-input-cell-id id cell-ids)
    (quiet! edit/start-edit vk id row-id col-id :click-pos pos)
    (flow/dispatch :editor.core.state.focus/request-focus id)
    (flow/dispatch :editor.selection.state/end-drag-select id)
    ;; The cell's editor context is built again as it goes into input mode.
    (flow/dispatch :common.reactions.state.emoji/load-emojis)
    (flow/dispatch :common.reactions.state.emoji/load-emojis)
    (flow/dispatch :editor.selection.move/set-orientation-from-point id text)
    (flow/dispatch :editor.core.state.focus/set-focus-dom-input-on-update id false)))

(declare press-cell-or-gap!)

(defn press!
  "The press `e` at board `pos` on the selected table `object`."
  [vk object ^js e pos]
  (let [db @flow/app-db
        id (:item-id object)]
    ;; A press on the cell in input mode is its editor's.
    (when-not (and (flow/sub db :board.input.state/is-input-object-id? id vk)
                   (= (get-in object [:data :edit-cell])
                      (when-let [[r c] (cell-index object pos)]
                        (let [[row-ids col-ids] (dims object)] [(nth row-ids r) (nth col-ids c)]))))
      (.stopPropagation e)
      (when (flow/sub db :board.input.state/is-input-object-id? id vk)
        ;; Another cell is pressed: the cell in input mode is left (it is no event).
        (quiet! editor-state/exit-input-mode id))
      (press-cell-or-gap! vk object e pos))))

(defn- press-cell-or-gap! [vk object ^js e pos]
  (let [db @flow/app-db
        id (:item-id object)]
    (when-let [cell (cell-index object pos)]
      (let [sel (get-in db [model/selection-key id])
            [row-ids col-ids] (dims object)
            cell-ids [(nth row-ids (first cell)) (nth col-ids (second cell))]
            ready (editor-state/ready-cell db id)]
        (cond
          ;; The cell whose editor is ready is pressed: its editor takes the press.
          (and (= ready cell-ids) (not (.-shiftKey e)))
          (click-into-cell! vk id cell-ids pos)

          ;; Any other press on a cell is a press as on an object (the pointer is
          ;; pressed on the cells, the auto-pan runs); shift takes in the cells up to
          ;; this one, the focus cell being this one.
          :else
          (do (flow/dispatch :common.table.selection.state/set-select-cell-mouse-pressed true)
              (cond
                (and (.-shiftKey e) sel) (quiet! select id (:anchor sel) cell :cells)
                (not (and sel (in-selection? sel cell) (not= (:anchor sel) (:focus sel))))
                (quiet! select id cell cell :cells))
              (press-cell! vk id e)
              (when ready (flow/dispatch :editor.core.state.focus/set-dom-focus id false))
              (.preventDefault e)))))))

(defmethod events/on-mouse-down :fresh-table [vk object ^js e pos]
  (let [db @flow/app-db
        id (:item-id object)
        default (get-method events/on-mouse-down :default)]
    (if (pressable? vk object e)
      (press! vk object e pos)
      (do (when-not (flow/sub db ::selection/selected-object-id? vk id)
            (quiet! clear id))
          (default vk object e pos)))))
