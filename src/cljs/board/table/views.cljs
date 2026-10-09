(ns board.table.views
  "What a selected table shows over the canvas: a thin outline round it or
  its selected cells, and once cells are selected the grips along its top and
  left (to select columns and rows) and the plus strips at its right and
  bottom (to add a column or row). Original: the table's selection outline
  (data-wc \"table-selection-outline\") and its grip bars, which the original
  draws with its table's DOM (common.table.*).
  Dragging a grip moves its columns or rows (a line shows where they would
  land), a line between two columns resizes the one before it (shift keeps the
  table's size), and the line between two grips shows a plus that inserts one.
  Original: common.table.reorder.*, resize.* and insert.* (main.js:384555-387963)."
  (:require [board.contextbar.state.frame :as frame]
            [board.input.state]
            [board.selection.state]
            [board.selection.views :as selection-views]
            [board.table.edit :as edit]
            [board.table.model :as model]
            [board.table.ops]
            [board.table.render :as table-render]
            [board.table.undo.state]
            [common.reactions.state.emoji]
            [common.table.dims.state :as dims-state]
            [common.table.views :as chrome]
            [common.table.state.ops]
            [common.table.dims.views]
            [common.table.editor.state :as editor-state]
            [common.table.pointer.state :as pointer]
            [common.table.reorder.state :as reorder]
            [common.table.resize.state]
            [common.table.selection.state :as selection-state]
            [editor.core.state.dimensions]
            [editor.core.state.focus]
            [editor.core.state.hover]
            [editor.plugin.hooks]
            [editor.selection.state]
            [board.table.select :as select]
            [board.table.state]
            [board.viewport.state :as viewport]
            [items.state :as items]
            [reagent.core :as r]
            [red.react :as react]
            [uni.flow :as flow :refer [<sub]]))

(defn- board-pos [vk ^js e]
  (flow/sub @flow/app-db ::viewport/window->board-pos vk {:x (.-pageX e) :y (.-pageY e)}))

(defn- mount-cell-editor!
  "The cell of `row-id` and `col-id` of table `table-id` has the focus and the
  mouse is up: its editor mounts and takes the keyboard. These are the events
  of the original's editor on mounting (the editor of the cell, tOi: the emojis
  its plugins want, the first click, the focus, the scroll to the caret, the
  cell's marks, its row's height to measure again, the editor's dims and the
  block it is in); when another cell was ready, its edit is done with first (a
  checkpoint) and its row measured again."
  [table-id row-id col-id kind]
  (let [db @flow/app-db
        prev (editor-state/ready-cell db table-id)
        rect (editor-state/cell-rect db table-id [row-id col-id])
        blocks (table-render/row-cells (items/get-item db row-id) col-id)]
    (flow/dispatch :common.reactions.state.emoji/load-emojis)
    (flow/dispatch :editor.selection.state/set-first-click-has-happened table-id false)
    (flow/dispatch :editor.core.state.focus/set-dom-focus table-id true)
    (flow/dispatch :editor.core.state.focus/set-focus-dom-input-on-update table-id false)
    (flow/dispatch :editor.selection.state/scroll-to table-id :cursor)
    (when (and prev (not= prev [row-id col-id]))
      (flow/dispatch :board.table.undo.state/reg-checkpoint table-id)
      (flow/dispatch :common.table.dims.state/schedule-refresh-row-height table-id (first prev)))
    ;; The grips of columns or rows give the cell's editor the keyboard.
    (when (not= :cells kind) (flow/dispatch :editor.core.state.focus/request-focus table-id))
    (flow/dispatch :common.table.editor.state/ensure-marks table-id row-id col-id)
    (flow/dispatch :common.table.dims.state/schedule-refresh-row-height table-id row-id)
    (flow/dispatch :editor.core.state.dimensions/update-dims table-id {:editor-rect rect})
    (flow/dispatch :editor.plugin.hooks/on-first-measure table-id)
    (flow/dispatch :editor.core.state.hover/set-hover-block-id (ffirst (sort-by (comp str :idx val) blocks)))
    (swap! flow/app-db editor-state/set-ready-cell table-id [row-id col-id])))

(defn- leave-cell-editor!
  "The cell editor of table `table-id` goes: the mouse is pressed on the
  cells (it mounts again once it is up), a range has been taken in (no editor
  is ready for it), or the table's cells are let go of, the editor's focus
  with them, the cell done with (a checkpoint) and its row measured again."
  [vk table-id]
  (let [db @flow/app-db
        cell (editor-state/ready-cell db table-id)]
    (cond
      (flow/sub db ::selection-state/select-cell-mouse-pressed?) nil
      ;; Grips are taken up: the cell is done with, and mounts again when they are dropped.
      (flow/sub db ::reorder/dragging?)
      (do (swap! flow/app-db editor-state/set-ready-cell table-id nil)
          (when cell
            (flow/dispatch :board.table.undo.state/reg-checkpoint table-id)
            (flow/dispatch :common.table.dims.state/schedule-refresh-row-height table-id (first cell))))
      (and (selection-state/selection db table-id)
           (flow/sub db :board.selection.state/selected-only-object-id? vk table-id))
      (swap! flow/app-db editor-state/set-ready-cell table-id nil)
      :else
      (do (swap! flow/app-db editor-state/set-ready-cell table-id nil)
          (when cell
            (flow/dispatch :common.table.selection.state/unfocus-cells table-id)
            (flow/dispatch :board.table.undo.state/reg-checkpoint table-id)
            (flow/dispatch :common.table.dims.state/schedule-refresh-row-height table-id (first cell)))))))

(defn- cell-editor*
  "The editor of the cell that has the focus, while the mouse is up."
  [vk table-id row-id col-id kind]
  (react/use-effect
   (fn [] (mount-cell-editor! table-id row-id col-id kind) js/undefined)
   #js [(str table-id row-id col-id)])
  ;; A press anywhere but on the cell takes the keyboard from its editor (the
  ;; DOM focus goes, as the browser has it).
  (react/use-effect
   (fn []
     (let [h (fn [^js e]
               (let [db @flow/app-db
                     table (items/get-item db table-id)
                     pos (flow/sub db ::viewport/window->board-pos vk {:x (.-pageX e) :y (.-pageY e)})]
                 (when-not (= [row-id col-id] (model/cell-at table pos))
                   (flow/dispatch :editor.core.state.focus/clear-focus))))]
       (.addEventListener js/window "mousedown" h true)
       #(.removeEventListener js/window "mousedown" h true)))
   #js [(str table-id row-id col-id)])
  ;; Typing on the cell that has the focus starts its input: the cell's editor
  ;; has the keyboard, and a character typed into it is the first of the text.
  ;; The cell takes the key first (capture) and alone: a character typed before
  ;; its editor is there must not also run a board shortcut (the wireframe "e"
  ;; opened the components picker, whose search box then took the focus from
  ;; the editor and the rest of the typing).
  (react/use-effect
   (fn []
     (let [h (fn [^js e]
               (let [^js t (.-target e)
                     editable? (and t (or (#{"INPUT" "TEXTAREA" "SELECT"} (.-tagName t)) (.-isContentEditable t)))]
                 (when (and (= 1 (count (.-key e))) (not editable?)
                            (not (.-metaKey e)) (not (.-ctrlKey e)) (not (.-altKey e))
                            (or (not (flow/sub @flow/app-db :board.input.state/is-input-object-id? table-id vk))
                                ;; Typed before the cell's editor is there to take it.
                                (some? (get-in @flow/app-db [:common.table.editor.state/first-text table-id]))))
                   (.preventDefault e)
                   (.stopPropagation e)
                   (swap! flow/app-db
                          (fn [db]
                            (let [typed (get-in db [:common.table.editor.state/first-text table-id])]
                              (cond-> (assoc-in db [:common.table.editor.state/first-text table-id] (str typed (.-key e)))
                                (nil? typed) (edit/start-edit vk table-id row-id col-id))))))))]
       (.addEventListener js/window "keydown" h true)
       #(.removeEventListener js/window "keydown" h true)))
   #js [(str table-id row-id col-id)])
  (react/use-effect
   (fn [] (fn [] (leave-cell-editor! vk table-id)))
   #js [(str table-id)])
  nil)

(defn- table-press
  "The table's own area while it is the only thing selected: a press on its
  cells is the table's (it never reaches the canvas, as the table is DOM in
  the original), and the pointer is over the table, not the canvas, while it
  is on it."
  [vk {:keys [x y width height] :as _rect} object]
  [:rect {:x x :y y :width width :height height :fill "rgba(0,0,0,0)"
          :on-mouse-down (fn [^js e]
                           (when (select/pressable? vk object e)
                             (select/press! vk object e (board-pos vk e))))
          :on-mouse-enter (fn [^js e]
                            (flow/dispatch (keyword "board.canvas.views.overlay" "on-mouse-leave'") vk
                                           {:page-xy {:x (.-pageX e) :y (.-pageY e)} :target (.-target e)
                                            :shift? (.-shiftKey e) :ctrl? (.-ctrlKey e) :alt? (.-altKey e)
                                            :defmod? (or (.-metaKey e) (.-ctrlKey e)) :buttons (.-buttons e)}))
          :on-mouse-leave #(flow/dispatch-sync ::viewport/set-pointer-over-canvas vk true :quiet)}])

(defmethod selection-views/object-selection* :fresh-table [vk object]
  (let [sel (<sub ::select/selection vk (:item-id object))
        only? (<sub :board.selection.state/selected-only-object-id? vk (:item-id object))]
    [:<>
     (when (and only? (not (<sub :board.input.state/is-input-object-id? (:item-id object) vk)))
       ^{:key :press} [table-press vk (get-in object [:data :rect]) object])
     ;; The lines between columns resize the one before.
     (let [{:keys [x]} (get-in object [:data :rect])
           [_ col-ids] (select/dims object)]
       (for [col-id (butlast col-ids)]
         (let [{cx :x w :width} (get-in object [:data :cols col-id])]
           ^{:key col-id} [chrome/resize-handle vk object col-id (+ x cx w 1)])))
     ^{:key :outline}
     [chrome/outline (if sel
                (select/rect object sel)
                (let [{:keys [x y width height]} (get-in object [:data :rect])]
                  {:x (inc x) :y (inc y) :width (- width 2) :height (- height 2)}))]
     (when sel
       [:<>
        (when-not (or (<sub ::dims-state/resizing?) (<sub ::reorder/dragging?)) ^{:key :tracker} [chrome/pointer-tracker])
        ^{:key :grips} [chrome/grips vk object sel]])
     ;; The cell that has the focus has its editor ready, once the mouse is up.
     (when (and sel (not (<sub ::selection-state/select-cell-mouse-pressed?)) (not (<sub ::reorder/dragging?)))
       (let [[row-ids col-ids] (select/dims object)
             ;; The cell the focus is in, or the first of the columns or rows the grips took in.
             [r c] (case (:kind sel)
                     :cells (:focus sel)
                     (:cols :rows) (:anchor sel)
                     nil)]
         (when (and r (< -1 r (count row-ids)) (< -1 c (count col-ids)))
           ^{:key :cell-editor} [:f> cell-editor* vk (:item-id object) (nth row-ids r) (nth col-ids c) (:kind sel)])))]))

;; The bar of grips along the table's top, which the context bar stays clear of.
(defmethod frame/contextbar-collision-rects :fresh-table [object]
  (let [{:keys [x y width]} (get-in object [:data :rect])]
    [{:x x :y (- y 30) :width width :height 30}]))
