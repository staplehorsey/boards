(ns board.table.contextbar
  "The context bars of a selected table: its text size, the color of its
  header and the five head styles; and, once cells are selected, their
  formatting (bold, italic and more marks, alignment, color, fill or outline)
  with what columns and rows can do (sort, remove, equal widths). Original:
  the table's f7 method (Uvj, iTi, JSi and fTi; main.js:335501, 500762) and
  the cell bar (GSi, gQi, xSi, TRi, BSi); its icon button gives the cells an
  icon beside their text."
  (:require [board.contextbar.state :as contextbar-state]
            [board.contextbar.views.controls :as c :refer [divider wide-divider group button]]
            [board.contextbar.views.palette :as palette :refer [frame text-size color-picker more-buttons selection-value]]
            [board.table.format :as format]
            [board.table.ops]
            [board.table.select :as select]
            [board.table.style :as style]
            [common.button :refer [styled-button]]
            [common.table.head.state.deco]
            [common.table.state.undo]
            [items.state :as items]
            [reagent.core :as r]
            [red.color]
            [theme.model]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private heads
  "The head styles in the order of the bar: [head-deco table-deco icon tooltip].
  Original: aTi."
  [[:outline :outline :table-header-plain-20 "Table with plain header"]
   [:fill :outline :table-header-fill-20 "Table with contrasting header"]
   [:alt :outline :table-alternating-row-20 "Table with alternating rows"]
   [:hide :outline :table-no-header-20 "Table without header"]
   [:hide :fill :obj-square-fill-20 "Filled table without header"]])

(defn- current-deco [ids vk]
  (selection-value ids vk #(style/deco-of @flow/app-db %)))

(defn- swatch-fill [theme color]
  (red.color/tint (theme.model/csscol theme color) 0.3))

(defn- table-bar [ids vk]
  (let [[head-deco :as current] (current-deco ids vk)
        n (count heads)]
    [frame {:ids ids :viewport-key vk}
     [text-size ids vk {}]
     [wide-divider]
     [color-picker ids vk {:tooltip (if (= :hide head-deco) "Table color" "Header color")
                           :fill-fn swatch-fill
                           :value-fn #(style/color-of @flow/app-db %)
                           :on-select (fn [ids color] (flow/dispatch :board.table.style/set-color ids color))}]
     [divider]
     (into [group]
           (map-indexed
            (fn [i [head table icon tooltip]]
              ^{:key tooltip}
              [button {:icon icon :tooltip tooltip :active? (= current [head table])
                       :first? (zero? i) :last? (= i (dec n))
                       :on-click #(when-not (= current [head table])
                                    (flow/dispatch :common.table.head.state.deco/set-style-decos ids head table)
                                    (flow/dispatch :common.table.state.undo/reg-checkpoint :undo/set-table-style))}]))
           heads)
     [more-buttons ids vk]]))

;; ---------------------------------------------------------------------------
;; The bar of selected cells

(def ^:private more-marks
  "[mark icon tooltip] of the marks behind the bar's three dots."
  [[:s :text-strikethrough-20 "Strikethrough"]
   [:code :text-code-inline-20 "Code"]
   [:highlight :text-highlight-20 "Highlight"]])

(defn- cell-values
  "(f row-id col-id cell) for each selected cell of `table` under `sel`."
  [db table sel f]
  (let [{:keys [rows cols]} (select/selected-ids table sel)]
    (for [r rows c cols] (f r c (format/cell-of db r c)))))

(defn- same [vs] (when (apply = vs) (first vs)))

(defn- cell-deco
  "The deco of a cell: its own, else the header's or the body's."
  [db table row-id cell]
  (or (:deco cell)
      (let [head (items/get-item db (get-in table [:data :head-id]))]
        (if (format/header-row? db table row-id)
          (if (= :outline (get-in head [:data :head-style :deco])) :outline :fill)
          (get-in head [:data :table-style :deco] :outline)))))

(defn- cell-color [db table row-id cell]
  (or (:color cell)
      (let [head (items/get-item db (get-in table [:data :head-id]))]
        (cond (format/header-row? db table row-id) (get-in head [:data :head-style :color] :silver)
              (= :hide (get-in head [:data :head-style :deco])) (get-in head [:data :head-style :color] :white)
              :else :white))))

(defn- mark-button [id mark icon tooltip first? last?]
  [button {:icon icon :tooltip tooltip :first? first? :last? last?
           :active? (boolean (format/marked? @flow/app-db id mark))
           :on-click #(flow/dispatch ::format/toggle-mark id mark)}])

(defn- more-formatting [id]
  (r/with-let [open? (r/atom false)]
    [:<>
     [button {:icon :ellipsis-1-vert-20 :tooltip (when-not @open? "More formatting options") :last? true
              :on-click #(c/toggle-on-click % open?)}]
     [c/menu {:visible? @open?}
      (for [[mark icon title] more-marks]
        ^{:key mark}
        [c/menu-item {:icon icon :title title :selected? (boolean (format/marked? @flow/app-db id mark))
                      :on-click #(flow/dispatch ::format/toggle-mark id mark)}])]]))

(def ^:private aligns
  [[:left :text-align-left-20 "Align to left" "ctx-bar-align-left"]
   [:center :text-align-center-20 "Center horizontally" "ctx-bar-align-center"]
   [:right :text-align-right-20 "Align to right" "ctx-bar-align-right"]])

(defn- cell-icon-footer
  "The bottom of the icon popup: left or right of the text, and Remove."
  [id names placement & {:keys [popup-visible?-]}]
  [:div {:style {:display :flex :justify-content :space-between :flex-shrink 0 :padding "10px 12px"
                 :background-color "var(--bg-menu-elevated)" :box-shadow "inset 0 1px 0 0 var(--border-subtle-elevated)"}}
   [palette/placement-menu placement #(flow/dispatch ::format/set-cell-icon-placement id %)]
   (when (seq names)
     [styled-button {:variant :flat :size :xs
                     :on-click (fn []
                                 (flow/dispatch ::format/set-cell-icon id nil)
                                 (when popup-visible?- (reset! popup-visible?- false)))}
      "Remove"])])

(defn- cell-icon-button
  "The icon of the selected cells: picked here, placed left or right of the text, or removed."
  [id table sel]
  (let [db @flow/app-db
        names (distinct (remove nil? (cell-values db table sel (fn [_ _ cell] (:icon-name cell)))))
        placement (same (cell-values db table sel (fn [_ _ cell] (:icon-placement cell))))]
    [palette/add-icon-button [id] :show-deco? false
     :icon-names names
     :on-pick #(flow/dispatch ::format/set-cell-icon id %)
     :footer [cell-icon-footer id names placement]]))

(defn- cell-bar [ids vk sel]
  (let [id (first ids)
        db @flow/app-db
        table (items/get-item db id)
        align (or (same (cell-values db table sel (fn [_ _ cell] (:text-align cell :left)))) :none)
        deco (same (cell-values db table sel (fn [r _ cell] (cell-deco db table r cell))))
        color (same (cell-values db table sel (fn [r _ cell] (cell-color db table r cell))))
        {:keys [r0 r1]} (select/bounds sel)
        [row-ids _] (select/dims table)
        all? (select/all-selected? table sel)
        header-only? (and (zero? r0) (zero? r1) (format/header-row? db table (first row-ids)))
        columns? (and (= :cols (:kind sel)) (not all?))
        rows? (and (= :rows (:kind sel)) (not header-only?))
        selected (select/selected-ids table sel)]
    [frame {:ids ids :viewport-key vk}
     [button {:icon :table-select-20 :tooltip "Table options" :shortcut ["Esc"]
              :on-click #(flow/dispatch ::select/clear id)}]
     [wide-divider]
     [group
      [mark-button id :b :text-bold-20 "Bold" true false]
      [mark-button id :i :text-italic-20 "Italic" false false]
      [more-formatting id]]
     [wide-divider]
     (into [group]
           (map-indexed (fn [i [value icon tooltip wc]]
                          ^{:key value}
                          [button {:icon icon :tooltip tooltip :data-wc wc :first? (zero? i) :last? (= i 2)
                                   :active? (= value align)
                                   :on-click #(flow/dispatch ::format/set-cell-style id :text-align (when (not= value :left) value))}]))
           aligns)
     [wide-divider]
     [color-picker ids vk {:fill-fn swatch-fill
                           :value-fn (constantly (or color :white))
                           :on-select (fn [_ color] (flow/dispatch ::format/set-cell-style id :color color))}]
     [wide-divider]
     [group
      [button {:icon :obj-square-fill-20 :tooltip "Fill" :first? true :active? (= deco :fill)
               :on-click #(flow/dispatch ::format/set-cell-style id :deco :fill)}]
      [button {:icon :obj-style-transparent-20 :tooltip "Outline" :last? true :active? (= deco :outline)
               :on-click #(flow/dispatch ::format/set-cell-style id :deco :outline)}]]
     [wide-divider]
     [cell-icon-button id table sel]
     (cond
       columns?
       [:<>
        [wide-divider]
        [button {:icon :sort-ascending-20 :tooltip "Sort ascending"
                 :on-click #(flow/dispatch :board.table.ops/sort-rows id (first (:cols selected)) false)}]
        [wide-divider]
        [button {:icon :delete-outline-20 :tooltip (if (> (count (:cols selected)) 1) "Remove columns" "Remove column")
                 :on-click #(flow/dispatch :board.table.ops/remove-columns id (:cols selected))}]
        [more-buttons ids vk :separator? true :duplicate? false :comment? false]]

       all?
       [:<>
        [wide-divider]
        [button {:icon :table-equalize-cols-20 :tooltip "Resize columns equally"
                 :on-click #(flow/dispatch :board.table.ops/equalize-columns id)}]
        [more-buttons ids vk :separator? true :duplicate? false :comment? false]]

       rows?
       [:<>
        [wide-divider]
        [button {:icon :delete-outline-20 :tooltip (if (> (count (:rows selected)) 1) "Remove rows" "Remove row")
                 :on-click #(flow/dispatch :board.table.ops/remove-rows id (:rows selected))}]
        [more-buttons ids vk :separator? true :duplicate? false :comment? false]]

       header-only?
       [more-buttons ids vk :separator? true :duplicate? false :comment? false]

       :else
       [more-buttons ids vk :separator? false :duplicate? false])]))

(defmethod contextbar-state/input-contextbar :fresh-table [_] nil)

(defmethod palette/options* :fresh-table [_ ids vk]
  (let [sel (when (= 1 (count ids)) (<sub ::select/selection vk (first ids)))]
    (if sel
      [cell-bar ids vk sel]
      [table-bar ids vk])))
