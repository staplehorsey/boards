(ns page.table.views
  "A table in a doc, drawn as the original draws it (the same table views as a
  board's, common.table.*): a grid of rows, each a grid of cells, between the
  doc's lines, its width the doc's text. The cells show the text of their
  blocks. A press on a cell focuses it (the table is then the one with the
  cursor, drawn with the grips and plus strips of common.table.views); the
  focused cell takes typing, Tab goes on to the next cell, Escape leaves the
  cell for the table and the table for the page. A cell being typed in is an
  editor of its own (plain text) inside the cell. Original: page.table.views
  and common.table.views (the :table block of the page editor,
  data-wc \"table-block\") with the cell editors of common.table.editor."
  (:require [board.contextbar.views.controls :as c]
            [board.editor.views :as editor-views]
            [board.table.contextbar :as bar-views]
            [board.table.model :as table-model]
            [clojure.string :as str]
            [common.table.dims.state :as dims-state]
            [common.table.reorder.state :as reorder]
            [common.table.state.table :as table-state]
            [common.table.views :as chrome]
            [editor.core.model.nodes :as nodes]
            [editor.core.state.undo]
            [items.state]
            [page.table.clipboard :as clipboard]
            [page.table.model :as model]
            [page.table.state :as state]
            [red.react :as react]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private trap
  [:span {:content-editable true
          :class "selection-trap us-02a20706 us-3d0e5c37 us-3d8ee0f3 us-a7b331c0 us-e2682575 us-29a0b051 us-968353c9 us-4286499f"}
   "﻿"])

(defn- leaf-style [marks]
  (cond-> {}
    (some #{:b} marks) (assoc :font-weight 700)
    (some #{:i} marks) (assoc :font-style :italic)
    (some #{:s} marks) (assoc :text-decoration :line-through)
    (some #{:code} marks) (assoc :font-family :monospace)
    (some #{:highlight} marks) (assoc :background-color "oklch(80% 0.1551 89 / 25%)")))

(defn- cell-text
  "The blocks of a cell as paragraphs of their runs; an empty block is a
  zero-width space, which keeps the line."
  [blocks]
  (let [blocks (sort-by (comp str :idx val) blocks)]
    (for [[id block] blocks]
      ^{:key (str id)}
      [:p {:style {:margin 0 :min-height "1lh"}}
       (let [leaves (nodes/leaves (:content block))]
         (if (seq leaves)
           (for [[i {:keys [text marks]}] (map-indexed vector leaves)]
             ^{:key i} [:span {:style (leaf-style (map nodes/mark-key marks))} text])
           "⁠"))])))

;; ---------------------------------------------------------------------------
;; The editor of the cell being typed in

(def ^:private cell-padding "Above and below a cell's text." 8)

(defn- measure-row!
  "Row `row-id`, which `el` is in, has the height its tallest cell's text needs
  (at least a line)."
  [^js el row-id]
  (js/requestAnimationFrame
   (fn []
     (when-let [row (some-> el (.closest "[role=row]"))]
       (let [texts (array-seq (.querySelectorAll row "[data-cell-text]"))]
         (flow/dispatch :page.table.state/set-row-height row-id
                        (apply max model/row-height-min (map #(dec (+ (* 2 cell-padding) (.-offsetHeight ^js %))) texts))))))))

(defn- cell-editor*
  "The plain-text editor of a cell: it takes the keyboard with the caret at the
  end of the text, writes what is typed into the cell, Tab goes to the next
  cell and Escape back to the cell. Its events stop here, as the page's editor
  would take them for its own text."
  [table-id row-id col-id text]
  (let [ref (react/use-ref nil)]
    (react/use-effect
     (fn []
       (let [^js el (.-current ref)
             stop (fn [^js e] (.stopPropagation e))
             key-down (fn [^js e]
                        (.stopPropagation e)
                        (case (.-key e)
                          "Tab" (do (.preventDefault e)
                                    (flow/dispatch-sync :page.table.state/move-focus table-id (if (.-shiftKey e) -1 1)))
                          "Escape" (do (.preventDefault e)
                                       (flow/dispatch-sync :page.table.state/leave-input table-id))
                          nil))
             input (fn [_]
                     (flow/dispatch-sync :page.table.state/set-cell-text row-id col-id (.-innerText el))
                     (measure-row! el row-id))
             events [["beforeinput" stop] ["keyup" stop] ["keypress" stop] ["copy" stop] ["cut" stop] ["paste" stop]
                     ["compositionstart" stop] ["compositionend" stop] ["keydown" key-down] ["input" input]]]
         (set! (.-textContent el) text)
         (.focus el)
         (let [sel (.getSelection js/window)
               range (.createRange js/document)]
           (.selectNodeContents range el)
           (.collapse range false)
           (.removeAllRanges sel)
           (.addRange sel range))
         (doseq [[type f] events] (.addEventListener el type f))
         (fn []
           (doseq [[type f] events] (.removeEventListener el type f))
           (measure-row! el row-id))))
     #js [(str table-id row-id col-id)])
    [:div {:ref ref :content-editable "plaintext-only" :spell-check false :suppress-content-editable-warning true
           :data-wc "table-cell-editor" :data-cell-text true
           :style {:outline :none :white-space :pre-wrap :min-height "1lh" :caret-color :transparent}}]))

;; ---------------------------------------------------------------------------
;; Cells

(defn- press!
  "A press on the cell of `row-id` and `col-id` of table `id`: it is focused (a
  drag takes in the cells it reaches); in the cell being typed in, the editor's
  own caret takes it."
  [ctx id row-id col-id ^js e]
  (let [db @flow/app-db]
    (when (and (zero? (.-button e))
               (not (and (flow/sub db ::state/input? id) (= [row-id col-id] (state/focused-cell db id)))))
      (.preventDefault e)
      (some-> js/document.activeElement .blur)
      (some-> (.getSelection js/window) .removeAllRanges)
      (flow/dispatch-sync ::state/press-cell id [row-id col-id] (.-shiftKey e))
      (let [last-cell (atom [row-id col-id])]
        (chrome/window-drag!
         (fn [^js ev]
           (let [table (table-state/table @flow/app-db id)
                 at (table-model/cell-at table (chrome/local-pos ctx ev))]
             (when (and at (not= at @last-cell))
               (reset! last-cell at)
               (flow/dispatch-sync ::state/extend-to id at))))
         (fn [_]))))))

(defn- cell
  "The cell of `row` in column `col-id`, `x` from the table's left and `width`
  wide: a box one line larger than the cell is, as the lines between cells are
  the boxes' own."
  [ctx head row col-id x width header?]
  (let [id (:item-id head)
        cell (get-in row [:data :cells col-id])
        marks (or (:marks cell) (when header? #{:b}))
        editing? (and (<sub ::state/input? id)
                      (= [(:item-id row) col-id] (<sub ::state/focused-cell id)))]
    [:div {:role (if header? "columnheader" "gridcell")
           :id (str "ce-" (:item-id row) "-" col-id)
           :on-mouse-down #(press! ctx id (:item-id row) col-id %)
           :style {:position :absolute :left (str x "px") :top 0 :width (str width "px") :height "100%"
                   :padding (str cell-padding "px 10px") :box-sizing :border-box :font-size "16px" :line-height "22px"
                   :text-align (name (:text-align cell :left))
                   :font-weight (if (contains? (set marks) :b) 700 400)
                   :background (if header? "rgb(225,229,236)" "transparent")
                   :color "var(--us-fg-base-3a2db074)"
                   :box-shadow (if header? "rgb(194,197,202) 0 0 0 1px" "0 0 0 1px var(--us-border-subtle-7ef9e9b5)")}}
     [:div {:data-cell-text (when-not editing? true)}
      (if editing?
        ^{:key (str id (:item-id row) col-id)} [:f> cell-editor* id (:item-id row) col-id (state/cell-text cell)]
        (cell-text (:blocks cell)))]]))

;; ---------------------------------------------------------------------------
;; The table with the cursor: its keys and its chrome

(defn- active-keys*
  "The keys of the table with the cursor while no cell is typed in, and a press
  elsewhere, which ends it."
  [id doc-id block-ref]
  (react/use-effect
   (fn []
     (let [key-down
           (fn [^js e]
             (let [db @flow/app-db
                   k (.-key e)
                   mod? (or (.-metaKey e) (.-ctrlKey e) (.-altKey e))
                   cell (state/focused-cell db id)
                   handled! (fn [f] (.preventDefault e) (.stopPropagation e) (f))]
               (when (and (= id (state/active db)) (not (flow/sub db ::state/input? id)))
                 (cond
                   (= "Escape" k)
                   (handled! #(flow/dispatch-sync (if (flow/sub db ::state/selection id) ::state/select-table ::state/deactivate) id))
                   ;; The page's undo and redo, which the editor would take if it had the keyboard.
                   (and (or (.-metaKey e) (.-ctrlKey e)) (not (.-altKey e)) (= "z" (.toLowerCase k)))
                   (handled! #(flow/dispatch-sync (if (.-shiftKey e) :editor.core.state.undo/redo :editor.core.state.undo/undo)
                                                  {:file-id doc-id :page? true} doc-id))
                   (and cell (= "Tab" k))
                   (handled! #(flow/dispatch-sync ::state/move-focus id (if (.-shiftKey e) -1 1)))
                   (and cell (not mod?) (#{"ArrowUp" "ArrowDown" "ArrowLeft" "ArrowRight"} k))
                   (handled! #(flow/dispatch-sync ::state/move-by-arrow id ({"ArrowUp" :up "ArrowDown" :down "ArrowLeft" :left "ArrowRight" :right} k)))
                   (and cell (= "Enter" k))
                   (handled! #(flow/dispatch-sync ::state/start-input id))
                   (and cell (not mod?) (= 1 (count k)))
                   (handled! #(flow/dispatch-sync ::state/type-into id k))))))
           ;; The cells selected are what is copied, cut and pasted over (the
           ;; text typed in a cell is the browser's own).
           copy (fn [cut? ^js e]
                  (let [db @flow/app-db]
                    (when (and (= id (state/active db)) (not (flow/sub db ::state/input? id)))
                      (when-let [{:keys [text html]} (clipboard/payload db id)]
                        (.preventDefault e)
                        (.setData (.-clipboardData e) "text/plain" text)
                        (.setData (.-clipboardData e) "text/html" html)
                        (when cut? (flow/dispatch-sync ::clipboard/clear id))))))
           paste (fn [^js e]
                   (let [db @flow/app-db]
                     (when (and (= id (state/active db)) (not (flow/sub db ::state/input? id)) (flow/sub db ::state/selection id))
                       (.preventDefault e)
                       (flow/dispatch-sync ::clipboard/paste id {:html (.getData (.-clipboardData e) "text/html")
                                                                  :text (.getData (.-clipboardData e) "text/plain")}))))
           copy-listener (partial copy false)
           cut-listener (partial copy true)
           press (fn [^js e]
                   (when-not (or (some-> (.-current block-ref) (.contains (.-target e)))
                                 (.closest (.-target e) "[data-wc=contextbar],[role=menu],[role=menubar],[role=dialog],[data-popover]"))
                     (flow/dispatch-sync ::state/deactivate)))]
       (.addEventListener js/window "keydown" key-down true)
       (.addEventListener js/window "mousedown" press true)
       (.addEventListener js/document "copy" copy-listener true)
       (.addEventListener js/document "cut" cut-listener true)
       (.addEventListener js/document "paste" paste true)
       (fn []
         (.removeEventListener js/window "keydown" key-down true)
         (.removeEventListener js/window "mousedown" press true)
         (.removeEventListener js/document "copy" copy-listener true)
         (.removeEventListener js/document "cut" cut-listener true)
         (.removeEventListener js/document "paste" paste true))))
   #js [(str id)])
  nil)

(defn- chrome-layer
  "What the table with the cursor shows over its cells: the outline of the
  selected cells (or of the table), and once cells are selected the grips and
  plus strips, with the lines between the columns that resize them."
  [ctx table sel input?]
  (let [{:keys [x y width height]} (get-in table [:data :rect])
        [_ col-ids] (table-model/dims table)]
    [:svg {:style {:position :absolute :left 0 :top 0 :width "100%" :height "100%" :overflow :visible :pointer-events :none :z-index 2}
           :data-wc "table-chrome"}
     (when-not input?
       ^{:key :outline}
       [chrome/outline (if sel
                         (table-model/selection-rect table sel)
                         {:x (inc x) :y (inc y) :width (- width 2) :height (- height 2)})])
     (when sel
       [:<>
        (for [col-id (butlast col-ids)]
          (let [{cx :x w :width} (get-in table [:data :cols col-id])]
            ^{:key (str col-id)} [chrome/resize-handle ctx table col-id (+ x cx w 0.5)]))
        (when-not (or (<sub ::dims-state/resizing?) (<sub ::reorder/dragging?))
          ^{:key :tracker} [chrome/pointer-tracker])
        ^{:key :grips} [chrome/grips ctx table sel]])]))

;; ---------------------------------------------------------------------------
;; The table's bar

(defn- doc-more
  "What ends the bar of a table in a doc: a button that lets go of the table."
  [id & _]
  [:<>
   [c/wide-divider]
   [c/button {:icon :close-20 :tooltip "Deselect"
              :on-click #(flow/dispatch ::state/deactivate)}]])

(defn- bar
  "The bar of table `id`, over its middle: the table's own (header, colors) or,
  with cells selected, theirs (marks, alignment, colors, and what the selected
  columns or rows can do)."
  [ctx id sel]
  [:div {:class "us-29a0b051 us-a0408afe us-792f39a2 us-a11a835d"
         :data-wc "contextbar"
         :style {:left "50%" :top "-88px" :transform "translateX(-50%)" :z-index 5}
         :on-mouse-down #(.preventDefault %)}
   [react/provider {:context c/context :value {:context-bar-pos {:x 0 :y 98}}}
    [:menu {:role "menubar" :aria-label "Table Context Bar"
            :class "preserve-editor-focus us-6dcb5fee us-702cc24b us-3a0e0a1b us-095ad1d2 us-2f55575a us-faac27e1 us-4bff2973 us-a11a835d us-4cda0f7c us-2f32db7d"}
     (if sel
       [bar-views/cell-bar-content [id] ctx sel #(into [doc-more id] %&)]
       [bar-views/table-bar-content [id] ctx #(vector doc-more id)])]]])

(defn- table-block*
  [attrs {:keys [item-id]}]
  (let [el (react/use-ref nil)
        head (<sub :items.state/item item-id)]
    (when head
      (let [doc-id (get-in head [:data :block :parent-id])
            children (<sub :items.state/parent-children doc-id)
            cols (model/col-ids head)
            rows (model/rows-of children item-id)
            header? (not= :hide (get-in head [:data :head-style :deco]))
            et (model/engine-table head children)
            active? (<sub ::state/active? item-id)
            sel (<sub ::state/selection item-id)
            ctx {:file-id doc-id :strip-gap 10 :strip-pad 0
                 :to-local (fn [{:keys [x y]}]
                             (if-let [^js e (.-current el)]
                               (let [r (.getBoundingClientRect e)]
                                 {:x (- x (.-scrollX js/window) (.-left r)) :y (- y (.-scrollY js/window) (.-top r))})
                               {:x x :y y}))}]
        [:div (-> attrs
                  (assoc :data-wc "table-block")
                  (assoc :style {:max-width "none" :margin "18px -65px" :position :relative}))
         trap
         [:div {:content-editable false :id (str "tbr-" item-id)}
          [:div {:ref #(set! (.-current el) %)
                 :style {:position :relative :width "700px" :margin "0 auto" "--table-chrome-accent" "var(--us-selection-rect-875f4407)"}}
           [:div {:id (str "tbc-" item-id) :role "grid"
                  :style {:position :relative :width (str (get-in et [:data :rect :width]) "px") :height (str (get-in et [:data :rect :height]) "px")
                           }}
            (for [[ri row] (map-indexed vector rows)]
              (let [{:keys [y height]} (get-in et [:data :rows (:item-id row)])]
                ^{:key (str (:item-id row))}
                [:div {:role "row" :id (str "ro-" (:item-id row))
                       :style {:position :absolute :left 0 :top (str y "px") :width "100%" :height (str height "px")}}
                 (for [col-id cols]
                   (let [{:keys [x width]} (get-in et [:data :cols col-id])]
                     ^{:key (str col-id)} [cell ctx head row col-id x width (and header? (zero? ri))]))]))]
           (when active?
             [:<>
              ^{:key :bar} [bar ctx item-id sel]
              ^{:key :keys} [:f> active-keys* item-id doc-id el]
              ^{:key :chrome} [chrome-layer ctx et sel (<sub ::state/input? item-id)]])]]
         trap]))))

(defn table-block
  "The block `block` ({:item-id head-id ...}) of a doc, inside the block element
  `attrs`."
  [attrs block]
  [:f> table-block* attrs block])

(reset! editor-views/table-block-view table-block)
