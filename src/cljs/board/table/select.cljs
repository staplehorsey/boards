(ns board.table.select
  "Which cells of a selected table are selected: one, a range, whole rows or
  whole columns. A press on a cell of the selected table selects it, shift or
  a drag takes in those between, the grips along the table select rows and
  columns, and Escape goes back to the table. Original: the table's cell
  selection (the table-selection-outline rects and the grips of
  common.table.*; main.js:335505-336210)."
  (:require [board.canvas.events :as events]
            [board.input.state]
            [board.selection.state :as selection]
            [board.table.edit]
            [board.table.model :as model]
            [board.viewport.state :as viewport]
            [common.table.selection.state]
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
  "Selects the cells from `anchor` to `focus` ([row-index col-index]) of
  table `id`; `kind` is :cells, :rows or :cols (what the grips took in)."
  [db id anchor focus kind]
  (assoc-in db [model/selection-key id] {:anchor anchor :focus focus :kind kind}))

(flow/reg-event ::select select)

(defn clear [db id] (update db model/selection-key dissoc id))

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
      (letfn [(index-of [v x] (first (keep-indexed (fn [i y] (when (= x y) i)) v)))]
        [(index-of row-ids row-id) (index-of col-ids col-id)]))))

(flow/reg-event ::extend
                ;; A drag over the cells of table `id` takes in those it has reached.
                (fn [db vk id pos]
                  (let [table (table-of db vk id)
                        sel (get-in db [model/selection-key id])]
                    (if-let [focus (and sel (cell-index table pos))]
                      (assoc-in db [model/selection-key id :focus] focus)
                      db))))

(defn- board-pos [vk ^js e]
  (flow/sub @flow/app-db ::viewport/window->board-pos vk {:x (.-pageX e) :y (.-pageY e)}))

(defn- drag-select!
  "Extends the selection of table `id` as the pointer moves, until it is
  released."
  [vk id]
  (let [move (fn [^js ev] (flow/dispatch ::extend vk id (board-pos vk ev)))
        up (fn up [_]
             (.removeEventListener js/window "mousemove" move)
             (.removeEventListener js/window "mouseup" up)
             (flow/dispatch :common.table.selection.state/set-select-cell-mouse-pressed false))]
    (flow/dispatch :common.table.selection.state/set-select-cell-mouse-pressed true)
    (.addEventListener js/window "mousemove" move)
    (.addEventListener js/window "mouseup" up)))

;; A press on a cell of the selected table selects the cell (shift takes in
;; the cells up to it), and a drag from it takes in more. Any other press is
;; the table's own, which ends the cell selection.
(defmethod events/on-mouse-down :fresh-table [vk object ^js e pos]
  (let [db @flow/app-db
        id (:item-id object)
        default (get-method events/on-mouse-down :default)]
    (if (and (zero? (.-button e))
             (flow/sub db ::selection/selected-only-object-id? vk id)
             (not (flow/sub db :board.input.state/is-input-object-id? id vk)))
      (if-let [cell (cell-index object pos)]
        (let [sel (get-in db [model/selection-key id])
              same-cell? (and sel (= :cells (:kind sel)) (= cell (:anchor sel) (:focus sel)))]
          (.stopPropagation e)
          (cond
            ;; A press on the cell that is already selected edits it.
            (and same-cell? (not (.-shiftKey e)))
            (let [[row-ids col-ids] (dims object)]
              (flow/dispatch-sync :board.table.edit/start-edit vk id (nth row-ids (first cell)) (nth col-ids (second cell))
                                  :click-pos pos))

            (and (.-shiftKey e) sel)
            (do (flow/dispatch-sync ::select id (:anchor sel) cell :cells)
                (drag-select! vk id))

            :else
            (do (flow/dispatch-sync ::select id cell cell :cells)
                (drag-select! vk id))))
        (default vk object e pos))
      (do (when-not (flow/sub db ::selection/selected-object-id? vk id)
            (flow/dispatch ::clear id))
          (default vk object e pos)))))
