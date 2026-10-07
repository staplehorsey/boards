(ns page.table.views
  "A table in a doc, drawn as the original draws it (the same table views as a
  board's, common.table.*): a grid of rows, each a grid of cells, between the
  doc's lines, its width the doc's text. The cells show the text of their
  blocks. Original: page.table.views and common.table.views (the :table block
  of the page editor, data-wc \"table-block\")."
  (:require [clojure.string :as str]
            [items.state]
            [editor.core.model.nodes :as nodes]
            [page.table.model :as model]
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

(defn- cell [head row col-id header?]
  (let [cell (get-in row [:data :cells col-id])
        marks (or (:marks cell) (when header? #{:b}))]
    [:div {:role (if header? "columnheader" "gridcell")
           :id (str "ce-" (:item-id row) "-" col-id)
           :style {:padding "7px 12px" :box-sizing :border-box :min-height "37px" :font-size "16px" :line-height "24px"
                   :text-align (name (:text-align cell :left))
                   :font-weight (if (contains? (set marks) :b) 700 400)
                   :background-color (if header? "var(--us-table-header-bg, rgb(224,231,236))" "var(--us-bg-base-4315fdef)")
                   :color "oklch(33% 0.029558 248)"}}
     (cell-text (:blocks cell))]))

(defn table-block
  "The block `block` ({:item-id head-id ...}) of a doc, inside the block element
  `attrs`."
  [attrs {:keys [item-id]}]
  (let [head (<sub :items.state/item item-id)]
    (when head
      (let [doc-id (get-in head [:data :block :parent-id])
            children (<sub :items.state/parent-children doc-id)
            cols (model/col-ids head)
            widths (map #(get-in head [:data :cols % :width]) cols)
            rows (model/rows-of children item-id)
            header? (not= :hide (get-in head [:data :head-style :deco]))
            template (str/join " " (map #(str % "px") widths))]
        [:div (-> attrs
                  (assoc :data-wc "table-block")
                  (assoc :style {:max-width "none" :margin "18px -65px" :position :relative}))
         trap
         [:div {:content-editable false :id (str "tbr-" item-id)}
          [:div {:id (str "tbc-" item-id) :role "grid"
                 :style {:width :max-content :margin "0 auto" :border-radius "3px" :overflow :hidden
                         :background-color "var(--us-bg-raised-fb5336af)" :padding "0.5px"}}
           (for [[ri row] (map-indexed vector rows)]
             ^{:key (str (:item-id row))}
             [:div {:role "row" :id (str "ro-" (:item-id row))
                    :style {:display :grid :grid-template-columns template :grid-gap "1px" :padding-bottom (when (< ri (dec (count rows))) "1px")}}
              (for [col-id cols]
                ^{:key (str col-id)} [cell head row col-id (and header? (zero? ri))])])]]
         trap]))))
