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
  (:require [app.contextbar.views :as contextbar-views]
            [board.comment.state]
            [board.contextbar.views.controls :as c]
            [board.editor.views :as editor-views]
            [board.table.contextbar :as bar-views]
            [board.table.model :as table-model]
            [clojure.string :as str]
            [color-mode.state]
            [common.table.dims.state :as dims-state]
            [common.table.reorder.state :as reorder]
            [common.table.state.table :as table-state]
            [common.table.views :as chrome]
            [editor.core.model.nodes :as nodes]
            [editor.core.state.undo]
            [editor.core.views.input :as input]
            [editor.selection.dom :as selection-dom]
            [items.state]
            [page.table.clipboard :as clipboard]
            [page.table.menu :as menu]
            [page.table.model :as model]
            [page.table.state :as state]
            [red.react :as react]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private header-colors
  "A header cell's fill and outline in light and dark mode, as the original's
  doc table draws them."
  {:light ["rgb(225,229,236)" "rgb(194,197,202)"] :dark ["rgb(48,52,56)" "rgb(98,104,109)"]})

(def ^:private trap
  [:span {:content-editable true :suppress-content-editable-warning true
          :class "selection-trap us-02a20706 us-3d0e5c37 us-3d8ee0f3 us-a7b331c0 us-e2682575 us-29a0b051 us-968353c9 us-4286499f"}
   "﻿"])

(def ^:private classes
  "The class names the original's table DOM has (its editors count their
  classes, so the names end in digits)."
  {:block "block7001" :p "p7002" :tc "tc7003" :row "row7004" :first-row "first-row7005" :last-row "last-row7006"
   :even-row "even-row7007" :odd-row "odd-row7008" :theme "theme-tables-tables-outline7009"
   :drop "drop-zone7010" :content "content7011" :view "view-mode7012" :hidden "hidden-selection7013"
   :placeholder "placeholder7014" :cursor "ph-cursor-start7015" :table "table7016"
   :b "b7017" :i "i7018" :s "s7019" :code "code7020" :highlight "mark7021"})

(def ^:private mark-tags {:b :b :i :i :s :s :code :code :highlight :mark})

(defn- leaf-view
  "A run of text of a cell's block, in an element for each of its marks."
  [row-id col-id idx {:keys [text marks]}]
  (reduce (fn [inner mark] [(mark-tags mark :span) {:class (classes mark)} inner])
          [:span {:class (str "node-view-ce-" row-id "-" col-id) :data-nidx (js/encodeURIComponent (str idx))} text]
          (reverse (filter mark-tags (map nodes/mark-key marks)))))

(defn- block-view
  "A block of a cell: a paragraph of its runs; an empty one holds the
  placeholder that keeps its line."
  [row-id col-id [id block]]
  (let [leaves (nodes/leaves (:content block))
        node (str "node-view-ce-" row-id "-" col-id)]
    [:p {:class (str (:block classes) " " (:p classes)) :style {:padding-left 0}}
     (if (seq leaves)
       (for [[i leaf] (map-indexed vector leaves)]
         ^{:key i} [leaf-view row-id col-id (:idx block) leaf])
       [:span {:class (str (:placeholder classes) " " node " " (:cursor classes) " us-9cf0b126 us-a7164f45")
               :data-nidx (js/encodeURIComponent (str (:idx block)))
               :style {"--placeholder-content" "\"\""}}
        "⁠" [:span {:class "us-6065b53b us-e2682575 us-a0802395"}]])]))

(defn- readonly-cell
  "The cell's text as the original shows it: in a read-only editor of its own
  (`content` is what is in its content element, the blocks by default)."
  [row-id col-id align blocks content]
  [:div {:class "us-44a0e978"}
   [:div {:class "us-44a0e978"}
    [:div {:class (str (:theme classes) " contextbar-theme-pages " (:drop classes) "   us-4bff2973")
           :data-wc "readonly-container" :id (str "editor-view-ce-" row-id "-" col-id)
           :style {:cursor "default" "--ideal-text-width" "auto" :text-align align}}
     [:style (str "." (:theme classes) "-content{color:var(--color-text);white-space:pre-wrap;overflow-wrap:break-word}")]
     [:div {:class "us-44a0e978"}
      [:div {:class (str (:content classes) " us-3965c3a6 us-44a0e978 " (:theme classes) "-content "
                         (:view classes) " " (:hidden classes))
             :content-editable false :data-slate-editor true :id (str "content-view-ce-" row-id "-" col-id)
             :spell-check false :tab-index 0 :suppress-content-editable-warning true
             :style {:caret-color "transparent" :padding "8px 10px"}}
       (or content
           (for [[id block] (sort-by (comp str :idx val) blocks)]
             ^{:key (str id)} [block-view row-id col-id [id block]]))]]]]])

;; ---------------------------------------------------------------------------
;; The editor of the cell being typed in

(defn- measure-row!
  "Row `row-id`, which `el` is in, has the height its tallest cell's text needs
  (at least a line)."
  [^js el row-id]
  (js/requestAnimationFrame
   (fn []
     (when-let [row (some-> el (.closest "[role=row]"))]
       (let [texts (array-seq (.querySelectorAll row "[data-slate-editor]"))]
         (flow/dispatch :page.table.state/set-row-height row-id
                        (apply max model/row-height-min (map #(dec (.-offsetHeight ^js %)) texts))))))))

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
           :data-wc "table-cell-editor"
           ;; The caret: the theme's, as the original's cell editor draws it.
           :style {:outline :none :white-space :pre-wrap :min-height "22px" :caret-color "var(--color-cursor)"}}]))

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
  "The cell of `row` in column `col-id` (its place is in the table's own
  stylesheet, by its class): the box, and the text in it, or its editor while it
  is typed in."
  [ctx head row col-id header? [first-row? last-row? first-col? last-col?]]
  (let [id (:item-id head)
        row-id (:item-id row)
        cell (get-in row [:data :cells col-id])
        editing? (and (<sub ::state/input? id)
                      (= [row-id col-id] (<sub ::state/focused-cell id)))
        align (name (:text-align cell :left))
        [header-bg header-line] (header-colors (if (<sub :color-mode.state/dark-mode?) :dark :light))]
    [:div {:class (str "co-" col-id " us-4bff2973") :role (if header? "columnheader" "gridcell")
           :id (str "ce-" row-id "-" col-id)
           :on-mouse-down #(press! ctx id row-id col-id %)
           :style (cond-> {:background (if header? header-bg "transparent")
                           :color "var(--us-fg-base-3a2db074)"
                           :z-index (if header? 5 3)}
                    (and first-row? first-col?) (assoc :border-top-left-radius "3px")
                    (and first-row? last-col?) (assoc :border-top-right-radius "3px")
                    (and last-row? first-col?) (assoc :border-bottom-left-radius "3px")
                    (and last-row? last-col?) (assoc :border-bottom-right-radius "3px")
                    true (assoc :box-shadow (if header? (str header-line " 0 0 0 1px") "0 0 0 1px var(--us-border-subtle-7ef9e9b5)")))}
     [readonly-cell row-id col-id align (:blocks cell)
      (when editing?
        ^{:key (str id row-id col-id)} [:f> cell-editor* id row-id col-id (state/cell-text cell)])]]))

;; ---------------------------------------------------------------------------
;; The table with the cursor: its keys and its chrome

(defn- edge?
  "Whether the focused cell of table `id` is in its last row (`direction` :down) or first (:up)."
  [db id direction]
  (let [[row-ids] (table-model/dims (table-state/table db id))
        [row] (state/focused-cell db id)]
    (and row (= row (if (= :down direction) (last row-ids) (first row-ids))))))

(defn- leave-table!
  "Up from the first row of table `id` or down from the last: the table lets go, and the caret goes
  to the end of the block before it or the start of the one after, in doc `doc-id`. Original: the
  table's arrow keys at its edges (select-default-cell's way out)."
  [id doc-id direction]
  (let [db @flow/app-db
        o (input/object db {:file-id doc-id :page? true} doc-id)
        ids (map key (input/sorted-blocks o))
        [before after] (split-with #(not= % id) ids)
        target (if (= :down direction)
                 (when-let [n (second after)] [n 0])
                 (when-let [b (last before)] [b (count (nodes/text (input/block-content o b)))]))]
    (when (and (seq after) target)
      (flow/dispatch-sync ::state/deactivate)
      (swap! flow/app-db assoc :editor.core.views.input/caret target)
      (some-> @selection-dom/current :place-caret! (apply []))
      true)))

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
               (when (and (= id (state/active db))
                          ;; (Typing into a cell just started: until its editor has the keyboard, the
                          ;; keys are still the table's: what is typed is the cell's text, Tab moves on.)
                          (or (not (flow/sub db ::state/input? id))
                              (not (some-> js/document.activeElement (.closest "[data-wc=table-cell-editor]"))))
                          ;; (A box that has the keyboard, a comment's, keeps it.)
                          (not (some-> ^js (.-target e) (.closest "input,textarea,select,[data-wc=comment-editor]"))))
                 (cond
                   (= "Escape" k)
                   (handled! #(flow/dispatch-sync (cond (flow/sub db ::state/input? id) ::state/leave-input
                                                        (flow/sub db ::state/selection id) ::state/select-table
                                                        :else ::state/deactivate)
                                                  id))
                   ;; The page's undo and redo, which the editor would take if it had the keyboard.
                   (and (or (.-metaKey e) (.-ctrlKey e)) (not (.-altKey e)) (= "z" (.toLowerCase k)))
                   (handled! #(flow/dispatch-sync (if (.-shiftKey e) :editor.core.state.undo/redo :editor.core.state.undo/undo)
                                                  {:file-id doc-id :page? true} doc-id))
                   (and cell (= "Tab" k))
                   (handled! #(flow/dispatch-sync ::state/move-focus id (if (.-shiftKey e) -1 1)))
                   (and cell (not mod?) (#{"ArrowUp" "ArrowDown"} k) (edge? db id ({"ArrowUp" :up "ArrowDown" :down} k)))
                   (handled! #(leave-table! id doc-id ({"ArrowUp" :up "ArrowDown" :down} k)))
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
                    (when (and (= id (state/active db)) (not (flow/sub db ::state/input? id))
                          ;; (A box that has the keyboard, a comment's, keeps it.)
                          (not (some-> ^js (.-target e) (.closest "input,textarea,select,[data-wc=comment-editor]"))))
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
    [:svg {:style {:position :absolute :left 0 :top 0 :width "100%" :height "100%" :overflow :visible :pointer-events :none :z-index 2
                   "--table-chrome-accent" "var(--us-fg-accent-blue-5536ed72)"}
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

(def ^:private quote-icons {1 :text-blockquote-20 2 :text-blockquote-2-20 3 :text-blockquote-3-20})

(defn- quote-controls
  "The Quote button of the table as a block, and the menu of its levels."
  [id]
  (r/with-let [open? (r/atom false)]
    (let [level (:quote-level (<sub ::state/block id) 0)]
      [:div {:class "us-4bff2973"}
       [c/group
        [c/button {:icon (quote-icons (min 3 (max 1 level))) :tooltip "Quote" :shortcut [c/mod-key ">"] :first? true
                   :active? (pos? level)
                   :on-click #(flow/dispatch ::state/set-quote-level id (if (pos? level) 0 1))}]
        [c/subopts-toggle {:tooltip (when-not @open? "Quote styles")
                           :on-click #(c/toggle-on-click % open?)}]]
       (when @open?
         [c/popover {:arrow-pos :bottom :class "us-bc7feefa us-63afd5f5 us-e8150d53"}
          [:div {:class "us-095ad1d2 us-1599eff6 us-8153fe30 us-2a093bc4" :style {:width (+ 12 (* 30 3))}}
           (for [l [1 2 3]]
             ^{:key l}
             [c/grid-item {:selected? (= l level) :size 30
                           :on-mouse-down (fn [^js e]
                                            (.preventDefault e)
                                            (reset! open? false)
                                            (flow/dispatch ::state/set-quote-level id l))}
              [c/symbol-icon {:icon (quote-icons l) :width 24 :height 24}]])]])])))

(defn- doc-more
  "What ends the bar of a table in a doc: for the table itself its indent and
  quote; the comment button (on the selected cell, else the table) when the
  bar has one; the More menu; and a button that lets go of the table. `opts`
  are those of palette/more-buttons (:comment?, :comment-target), and :table?
  for the bar of the table."
  [id ctx & {:keys [comment? comment-target table?] :or {comment? true}}]
  [:<>
   (when table?
     [:<>
      [c/wide-divider]
      [c/group
       [c/button {:icon :text-outdent-20 :tooltip "Decrease indent" :shortcut [c/shift-key "Tab"] :first? true
                  :on-click #(flow/dispatch ::state/indent id -1)}]
       [c/button {:icon :text-indent-20 :tooltip "Increase indent" :shortcut ["Tab"] :last? true
                  :on-click #(flow/dispatch ::state/indent id 1)}]]
      [c/wide-divider]
      [quote-controls id]])
   (when comment?
     [:<>
      [c/wide-divider]
      [c/button {:icon :comment-outline-20 :aria-label :comment :tooltip "Add comment"
                 :shortcut [c/mod-key c/alt-key "M"]
                 :on-click #(flow/dispatch :board.comment.state/start-comment
                                           {:file-id (:file-id ctx) :page? true} (or comment-target id))}]])
   [c/wide-divider]
   [contextbar-views/option-menu {:menu (if table? ::menu/block ::menu/menu)
                                  :props {:table-id id :file-id (:file-id ctx)}}]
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
       [bar-views/cell-bar-content [id] ctx sel #(into [doc-more id ctx] %&)]
       [bar-views/table-bar-content [id] ctx #(vector doc-more id ctx :comment? false :table? true)])]]])

(defn- table-css
  "The table's own rules: where its rows and columns are."
  [et rows cols]
  (str "." (:row classes) "{position:absolute;left:0;width:100%}"
       "." (:content classes) "{font-size:16px;line-height:22px}"
       "." (:p classes) "{margin:0;min-height:22px}"
       (apply str (for [r rows :let [{:keys [height]} (get-in et [:data :rows (:item-id r)])]]
                    (str "#ro-" (:item-id r) "{height:" (inc height) "px}")))
       (apply str (for [c cols :let [{:keys [x width]} (get-in et [:data :cols c])]]
                    (str ".co-" c "{position:absolute;left:" x "px;top:.5px;width:" width "px;height:calc(100% - 1px)}")))))

(defn- row-view [ctx head et rows cols header? [ri row]]
  (let [{:keys [y]} (get-in et [:data :rows (:item-id row)])
        n (count rows)
        first? (zero? ri)
        last? (= ri (dec n))]
    [:div {:class (str (:row classes) " "
                       (if first?
                         (str (:first-row classes) " us-2e0d3297 us-a8572c34")
                         (str (when last? (str (:last-row classes) " "))
                              (if (odd? ri) (:even-row classes) (:odd-row classes)) " us-29a0b051")))
           :id (str "ro-" (:item-id row)) :role "row"
           :style {:top (str (- y 0.5) "px")}}
     (for [[ci col-id] (map-indexed vector cols)]
       ^{:key (str col-id)}
       [cell ctx head row col-id (and header? first?)
        [first? last? (zero? ci) (= ci (dec (count cols)))]])]))

(defn- table-block*
  [attrs {:keys [item-id indent quote-level] :or {indent 0 quote-level 0}}]
  (let [el (react/use-ref nil)
        head (<sub :items.state/item item-id)]
    (when head
      (let [doc-id (get-in head [:data :block :parent-id])
            children (<sub :items.state/parent-children doc-id)
            cols (model/col-ids head)
            rows (model/rows-of children item-id)
            header? (not= :hide (get-in head [:data :head-style :deco]))
            et (model/engine-table head children)
            {:keys [width height]} (get-in et [:data :rect])
            shift (+ (* 26 indent) (* 16 quote-level))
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
                  (update :class #(str (first (str/split (str %) #" ")) " " (:table classes) " us-1f9b0070"))
                  (assoc :style {:height (str height "px") :max-width "none" :margin "18px -65px"}))
         trap
         [:div {:class "us-4bff2973 us-90a05528" :content-editable false :id (str "tbr-" item-id)
                :ref #(set! (.-current el) %)
                :style (if (zero? shift)
                         {:width "700px" :margin "auto"}
                         ;; (Each level of indent is a line, a quote a bar and its space.)
                         {:width "700px" :margin-right "auto" :margin-left (str "calc(50% - 350px + " shift "px)")})}
          (when (pos? quote-level)
            [:div {:style {:position :absolute :top 0 :bottom 0 :width 3 :left (str "-" shift "px")
                           :background "var(--us-fg-accent-blue-5536ed72)"}}])
          [:div {:aria-multiselectable true :id (str "tbc-" item-id) :role "grid"
                 :class (str (:tc classes) " us-4bff2973 us-6af6dbd8 us-1ef2e975 us-65cc9983 us-2f32db7d")
                 :style {:left 0 :width (str width "px") :min-height (str height "px")}}
           [:style (table-css et rows cols)]
           [:div {:class "us-29a0b051 us-a7b331c0 us-2c0f3c06 us-9439b0c4 us-7cf65533"
                  :style {:width (str width "px") :height (str height "px") :background-color "var(--us-bg-page-b93984ee)"}}]
           (for [ir (map-indexed vector rows)]
             ^{:key (str (:item-id (second ir)))} [row-view ctx head et rows cols header? ir])]
          (when active?
            [:<>
             ^{:key :bar} [bar ctx item-id sel]
             ^{:key :keys} [:f> active-keys* item-id doc-id el]
             ^{:key :chrome} [chrome-layer ctx et sel (<sub ::state/input? item-id)]])]
         trap]))))

(defn table-block
  "The block `block` ({:item-id head-id ...}) of a doc, inside the block element
  `attrs`."
  [attrs block]
  [:f> table-block* attrs block])

(reset! editor-views/table-block-view table-block)
