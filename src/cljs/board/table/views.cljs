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
            [common.table.insert.views.col]
            [common.table.insert.views.row]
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

(def ^:private purple "var(--us-fg-accent-purple-4f1c4388)")

(defn- outline
  "The outline of `rect` (a cell range), a pixel and a half wide two pixels
  outside it, over a tint of the selection color."
  [{:keys [x y width height]}]
  (let [w 1.5
        x (- x 2) y (- y 2) width (+ width 4) height (+ height 4)]
    [:g {:data-wc "table-selection-outline"}
     [:rect {:x x :y y :width width :height height :rx 2 :ry 2
             :fill "color-mix(in srgb,var(--us-selection-rect-875f4407) 3%,transparent)" :stroke :none
             :pointer-events :none}]
     [:rect {:x (+ x (/ w 2)) :y (+ y (/ w 2)) :width (- width w) :height (- height w) :rx 2 :ry 2
             :fill :none :stroke "var(--us-selection-rect-875f4407)" :stroke-width w :pointer-events :none}]]))

(defn- strip
  "A white bar round the outer box `{:x :y :width :height}`, with the
  children drawn in it."
  [vk {:keys [x y width height]} & children]
  (into [:g {:on-mouse-enter #(flow/dispatch-sync ::viewport/set-pointer-over-canvas vk false :quiet)
             :on-mouse-leave #(flow/dispatch-sync ::viewport/set-pointer-over-canvas vk true :quiet)}
         [:rect {:x (+ x 0.5) :y (+ y 0.5) :width (dec width) :height (dec height) :rx 4 :ry 4
                 :fill "var(--us-bg-raised-fb5336af)" :stroke "rgb(224,231,236)" :stroke-width 1
                 :style {:filter "drop-shadow(0 1.5px 2.5px rgba(0,0,0,0.05))"}}]]
        children))

(declare suppress-click?)

(defn- grip
  "A button over `box` that `on-click` presses, selected or not (`on-down` takes
  the press first, to drag the grip); `icon` draws at its center."
  [{:keys [x y width height]} selected? on-click icon & [on-down]]
  (let [cx (+ x (/ width 2)) cy (+ y (/ height 2))]
    [:g {:cursor :pointer
         :on-mouse-down (fn [^js e] (if on-down (on-down e) (.stopPropagation e)))
         :on-click (fn [^js e] (.stopPropagation e) (when-not @suppress-click? (on-click e)))}
     [:rect {:x x :y y :width width :height height :rx 3 :ry 3
             :fill (if selected? purple "rgba(0,0,0,0)")}]
     (when icon
       [:g {:fill (if selected? "#fff" purple) :pointer-events :none}
        (icon cx cy)])]))

(defn- bars-icon
  "Three bars side by side (a column's grip) or stacked (a row's)."
  [vertical?]
  (fn [cx cy]
    (if vertical?
      (for [dx [-5 -1 3]] ^{:key dx} [:rect {:x (+ cx dx) :y (- cy 3) :width 2 :height 6 :rx 0.5}])
      (for [dy [-5 -1 3]] ^{:key dy} [:rect {:x (- cx 3) :y (+ cy dy) :width 6 :height 2 :rx 0.5}]))))

(defn- one-bar-icon [cx cy] [:rect {:x (- cx 1) :y (- cy 4) :width 2 :height 8 :rx 0.5}])
(defn- dash-icon [cx cy] [:rect {:x (- cx 3) :y (- cy 1) :width 6 :height 2 :rx 0.5}])

(defn- plus-icon [cx cy]
  [:g {:stroke purple :stroke-width 2 :fill :none :pointer-events :none}
   [:line {:x1 (- cx 4) :x2 (+ cx 4) :y1 cy :y2 cy}]
   [:line {:x1 cx :x2 cx :y1 (- cy 4) :y2 (+ cy 4)}]])

(declare board-pos window-drag!)

(defn- plus-strip
  "A strip that adds columns or rows at the end of the table: a press on it
  `start!`s, the release `finish!`es with how far along the table the pointer
  went (`axis`, :x or :y)."
  [vk {:keys [x y width height] :as box} axis start! finish!]
  [:g {:cursor :pointer
       :on-mouse-down (fn [^js e]
                        (.stopPropagation e)
                        (when (zero? (.-button e))
                          (let [from (axis (board-pos vk e))]
                            (start!)
                            (window-drag! (fn [_])
                                          (fn [^js ev] (finish! (- (axis (board-pos vk ev)) from)))))))}
   [strip vk box [plus-icon (+ x (/ width 2)) (+ y (/ height 2))]]])

(defn- board-pos [vk ^js e]
  (flow/sub @flow/app-db ::viewport/window->board-pos vk {:x (.-pageX e) :y (.-pageY e)}))

(defn- window-drag!
  "Runs `move` for each pointer move and `up` once at the release."
  [move up]
  (let [m (fn [^js e] (move e))
        u (fn u [^js e]
            (.removeEventListener js/window "mousemove" m)
            (.removeEventListener js/window "mouseup" u)
            (up e))]
    (.addEventListener js/window "mousemove" m)
    (.addEventListener js/window "mouseup" u)))

(defn- resize-handle
  "The line between a column and the next, which resizes the column when it
  is pulled. Original: the resize handles (common.table.resize)."
  [vk table col-id x]
  (r/with-let [hover? (r/atom false)]
    (let [{ty :y th :height} (get-in table [:data :rect])
          id (:item-id table)
          resizing? (= col-id (:col-id (<sub ::dims-state/resize-state)))
          on? (or @hover? resizing?)]
      [:g {:cursor "ew-resize"
           :on-mouse-enter #(reset! hover? true) :on-mouse-leave #(reset! hover? false)
           :on-mouse-down (fn [^js e]
                            (when (zero? (.-button e))
                              (.stopPropagation e) (.preventDefault e)
                              (let [start (:x (board-pos vk e))
                                    width (get-in table [:data :cols col-id :width])]
                                ;; A press on the line takes the pointer from the editor.
                                (flow/dispatch :editor.core.state.focus/clear-focus)
                                (flow/dispatch ::dims-state/start-resizing id col-id)
                                (flow/dispatch :board.table.state/on-resize-start id)
                                (window-drag! (fn [^js ev]
                                                (flow/dispatch ::dims-state/update-resizing (+ width (- (:x (board-pos vk ev)) start)) (.-shiftKey ev))
                                                (flow/dispatch :common.table.resize.state/resize))
                                              (fn [_]
                                                (flow/dispatch :common.table.resize.state/track-resize-changes)
                                                (flow/dispatch :board.table.state/on-resize-finish id)
                                                (flow/dispatch ::dims-state/stop-resizing))))))}
       [:rect {:x (- x 4) :y (- ty 1) :width 8 :height (+ th 2) :fill "rgba(0,0,0,0)"}]
       (when on?
         [:rect {:x (- x 1) :y (- ty 1) :width 2 :height (+ th 2) :fill purple :pointer-events :none}])])))

(defn- insert-plus
  "The plus on the line between two grips that puts a column or row there."
  [{:keys [x y]} on-click]
  [:g {:cursor :pointer
       :on-mouse-down (fn [^js e] (.stopPropagation e))
       :on-click (fn [^js e] (.stopPropagation e) (on-click))}
   [:circle {:cx x :cy y :r 9 :fill "var(--us-bg-raised-fb5336af)" :stroke "rgb(224,231,236)" :stroke-width 1
             :style {:filter "drop-shadow(0 1.5px 2.5px rgba(0,0,0,0.1))"}}]
   [plus-icon x y]])

(defn- drop-line
  "Where grips being moved would land: a line along the table with a dot at its start."
  [{:keys [x y width height]} kind at]
  (if (= :cols kind)
    [:g {:pointer-events :none}
     [:line {:x1 at :x2 at :y1 y :y2 (+ y height) :stroke purple :stroke-width 2}]
     [:circle {:cx at :cy y :r 5 :fill "#fff" :stroke purple :stroke-width 2}]]
    [:g {:pointer-events :none}
     [:line {:y1 at :y2 at :x1 x :x2 (+ x width) :stroke purple :stroke-width 2}]
     [:circle {:cy at :cx x :r 5 :fill "#fff" :stroke purple :stroke-width 2}]]))

(defonce ^:private suppress-click? (atom false))

(defn- grip-drag!
  "A press on a grip: released where it was it selects (the grip's click); on a
  grip of the selection, moved, it takes the selected columns or rows and
  drops them where the pointer lets go (a grip not in the selection is not
  draggable: selection-draggable?). A press ends the editing of a cell."
  [vk table kind i sel ^js e]
  (when (zero? (.-button e))
    (.stopPropagation e)
    (flow/dispatch :editor.core.state.focus/clear-focus)
    (let [id (:item-id table)
          start (board-pos vk e)
          dragging? (atom false)
          last-target (atom 0)
          {:keys [x y]} (get-in table [:data :rect])
          [row-ids col-ids] (select/dims table)
          all (if (= :cols kind) col-ids row-ids)
          {:keys [r0 r1 c0 c1]} (select/bounds sel)
          [lo hi] (if (= :cols kind) [c0 c1] [r0 r1])
          taken? (and (= kind (:kind sel)) (<= lo i hi))
          [lo hi] (if taken? [lo hi] [i i])
          moved (subvec all lo (inc hi))]
      (window-drag!
       (fn [^js ev]
         (let [p (board-pos vk ev)
               d (js/Math.hypot (- (:x p) (:x start)) (- (:y p) (:y start)))]
           (when (and taken? (not @dragging?) (< 3 d))
             (reset! dragging? true)
             (flow/dispatch-sync ::reorder/set-dragged-ids id kind moved))
           ;; The drop target follows the pointer as the browser's drag over events come:
           ;; one in a hundred milliseconds or so.
           (when (and @dragging? (<= 100 (- (js/Date.now) @last-target)))
             (reset! last-target (js/Date.now))
             (flow/dispatch-sync ::reorder/set-drop-target-from-window-coords p))))
       (fn [^js ev]
         (if @dragging?
           (do (flow/dispatch-sync ::reorder/set-drop-target-from-window-coords (board-pos vk ev))
               ;; The editor of the cell takes the keyboard again as the grips are dropped.
               (flow/dispatch :editor.core.state.focus/request-focus id)
               (flow/dispatch-sync ::reorder/drag-end)
               ;; The click that follows a drag is not a press of the grip.
               (js/setTimeout #(reset! suppress-click? false) 0)
               (reset! suppress-click? true))
           nil))))))

(defn- pointer-tracker
  "Reports the window's pointer moves while a table is selected and nothing is
  being resized or dragged (common.table.pointer.state/set-pointer-page-pos).
  Original: YTi, mounted by ZTi while the table is selected (xhf)."
  []
  (r/with-let [h (fn [^js e] (flow/dispatch ::pointer/set-pointer-page-pos {:x (.-pageX e) :y (.-pageY e)}))
               _ (.addEventListener js/window "mousemove" h)]
    nil
    (finally (.removeEventListener js/window "mousemove" h))))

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
                   (swap! flow/app-db
                          (fn [db]
                            (let [typed (get-in db [:common.table.editor.state/first-text table-id])]
                              (cond-> (assoc-in db [:common.table.editor.state/first-text table-id] (str typed (.-key e)))
                                (nil? typed) (edit/start-edit vk table-id row-id col-id))))))))]
       (.addEventListener js/window "keydown" h)
       #(.removeEventListener js/window "keydown" h)))
   #js [(str table-id row-id col-id)])
  (react/use-effect
   (fn [] (fn [] (leave-cell-editor! vk table-id)))
   #js [(str table-id)])
  nil)

(defn- grips [vk table sel]
  (let [{:keys [x y width height]} (get-in table [:data :rect])
        ;; Where the pointer is on the board, for the plus on the line between two grips.
        pointer (when-let [pp (<sub ::pointer/pointer-page-pos)]
                  (flow/sub @flow/app-db ::viewport/window->board-pos vk pp))
        in-box? (fn [{bx :x by :y bw :width bh :height}]
                  (and pointer (<= bx (:x pointer) (+ bx bw)) (<= by (:y pointer) (+ by bh))))
        id (:item-id table)
        [row-ids col-ids] (select/dims table)
        {:keys [r0 r1 c0 c1]} (select/bounds sel)
        nr (count row-ids) nc (count col-ids)
        all? (select/all-selected? table sel)
        cols-sel? (or all? (= :cols (:kind sel)))
        rows-sel? (or all? (= :rows (:kind sel)))
        ;; A press takes in `from` to `to`; with shift, from where the selection began.
        take-in (fn [kind from to ^js e]
                  (let [anchor (if (and (.-shiftKey e) (= kind (:kind sel))) (:anchor sel) from)
                        ids (if (= :cols kind) col-ids row-ids)
                        at (if (= :cols kind) second first)]
                    (flow/dispatch (if (= :cols kind)
                                     :common.table.selection.state/set-focus-anchor-col-id
                                     :common.table.selection.state/set-focus-anchor-row-id)
                                   id (nth ids (at anchor)) (nth ids (at to)))))
        top {:x (dec x) :y (- y 30) :width (+ width 2) :height 20}
        left {:x (- x 30) :y (dec y) :width 20 :height (+ height 2)}
        col-box (fn [i] (let [{cx :x cw :width} (get-in table [:data :cols (nth col-ids i)])]
                          {:x (+ x cx -2) :width (+ cw 4)}))
        row-box (fn [i] (let [{ry :y rh :height} (get-in table [:data :rows (nth row-ids i)])]
                          {:y (+ y ry -2) :height (+ rh 4)}))
        ;; The selected columns (or rows) are one button between the first and last.
        col-line (fn [i] (if (zero? i) x (+ x (get-in table [:data :cols (nth col-ids i) :x]) -1)))
        row-line (fn [i] (if (zero? i) y (+ y (get-in table [:data :rows (nth row-ids i) :y]) -1)))
        ;; The plus shows on the line between two grips the pointer is near, over the bar.
        hover-col (when (in-box? top) (first (filter #(< (js/Math.abs (- (:x pointer) (col-line %))) 8) (range nc))))
        hover-row (when (in-box? left) (first (filter #(< (js/Math.abs (- (:y pointer) (row-line %))) 8) (range nr))))
        col-union (when cols-sel?
                    (let [a (col-box c0) b (col-box c1)]
                      {:x (:x a) :width (- (+ (:x b) (:width b)) (:x a))}))
        row-union (when rows-sel?
                    (let [a (row-box r0) b (row-box r1)]
                      {:y (:y a) :height (- (+ (:y b) (:height b)) (:y a))}))]
    [:g {:data-wc "table-grips"}
     [strip vk top
      (for [i (range nc)
            :when (not (and cols-sel? (<= c0 i c1)))]
        ^{:key i}
        [grip (assoc (col-box i) :y (inc (:y top)) :height 18)
         false #(take-in :cols [0 i] [(dec nr) i] %) (bars-icon true) #(grip-drag! vk table :cols i sel %)])
      (when col-union
        ^{:key :selected}
        [grip (assoc col-union :y (inc (:y top)) :height 18)
         true #(take-in :cols [0 c0] [(dec nr) c1] %) (if all? dash-icon (bars-icon true)) #(grip-drag! vk table :cols c0 sel %)])
      ;; The plus on the line between two grips the pointer is at.
      (when-let [i hover-col]
        [insert-plus {:x (col-line i) :y (:y top)} #(flow/dispatch :common.table.state.ops/insert-column id i)])]
     [strip vk left
      (for [i (range nr)
            :when (not (and rows-sel? (<= r0 i r1)))]
        ^{:key i}
        [grip (assoc (row-box i) :x (inc (:x left)) :width 18)
         false #(take-in :rows [i 0] [i (dec nc)] %) (if (zero? i) one-bar-icon (bars-icon false)) #(grip-drag! vk table :rows i sel %)])
      (when row-union
        ^{:key :selected}
        [grip (assoc row-union :x (inc (:x left)) :width 18)
         true #(take-in :rows [r0 0] [r1 (dec nc)] %)
         (cond (and (zero? r0) (zero? r1)) one-bar-icon
               all? nil
               :else (bars-icon false))
         #(grip-drag! vk table :rows r0 sel %)])
      (when-let [i hover-row]
        [insert-plus {:x (:x left) :y (row-line i)} #(flow/dispatch :common.table.state.ops/insert-row id i)])
      (when (and all? (pos? nr))
        ;; The header's grip shows through the merged button.
        (let [b (row-box 0)]
          ^{:key :header-icon}
          [:g {:fill "#fff" :pointer-events :none}
           (one-bar-icon (+ (:x left) 10) (+ (:y b) (/ (:height b) 2)))]))]
     (when-let [{:keys [kind target ids]} (<sub ::reorder/dnd vk id)]
       (when target
         (let [others (vec (remove (set ids) (if (= :cols kind) col-ids row-ids)))
               [k pos size origin] (if (= :cols kind) [:cols :x :width x] [:rows :y :height y])
               at (if (zero? target)
                    (- (+ origin (get-in table [:data k (first others) pos])) 1)
                    (let [c (nth others (dec target))]
                      (+ origin (get-in table [:data k c pos]) (get-in table [:data k c size]) 1)))]
           [drop-line {:x x :y y :width width :height height} kind at])))
     [plus-strip vk {:x (+ x width 12) :y (dec y) :width 20 :height (+ height 2)} :x
      #(flow/dispatch-sync :common.table.insert.views.col/drag-update-cols-start id)
      #(flow/dispatch-sync :common.table.insert.views.col/drag-update-cols-finish vk id %)]
     [plus-strip vk {:x (dec x) :y (+ y height 12) :width (+ width 2) :height 20} :y
      #(flow/dispatch-sync :common.table.insert.views.row/drag-update-rows-start id)
      #(flow/dispatch-sync :common.table.insert.views.row/drag-update-rows-finish vk id %)]]))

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
           ^{:key col-id} [resize-handle vk object col-id (+ x cx w 1)])))
     ^{:key :outline}
     [outline (if sel
                (select/rect object sel)
                (let [{:keys [x y width height]} (get-in object [:data :rect])]
                  {:x (inc x) :y (inc y) :width (- width 2) :height (- height 2)}))]
     (when sel
       [:<>
        (when-not (or (<sub ::dims-state/resizing?) (<sub ::reorder/dragging?)) ^{:key :tracker} [pointer-tracker])
        ^{:key :grips} [grips vk object sel]])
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
