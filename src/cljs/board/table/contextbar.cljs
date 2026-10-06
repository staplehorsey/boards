(ns board.table.contextbar
  "The context bar of a selected table: its text size, the color of its
  header and the five head styles. Original: the table's f7 method (Uvj, iTi,
  JSi and fTi; main.js:335501, 500762).
  TODO(port): the bar of a selected cell, row or column (GSi)."
  (:require [board.contextbar.views.controls :as c :refer [divider wide-divider group button]]
            [board.contextbar.views.palette :as palette :refer [frame text-size color-picker more-buttons selection-value]]
            [board.table.style :as style]
            [common.table.head.state.deco]
            [common.table.state.undo]
            [red.color]
            [theme.model]
            [uni.flow :as flow]))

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

(defmethod palette/options* :fresh-table [_ ids vk]
  (let [[head-deco table-deco :as current] (current-deco ids vk)
        n (count heads)]
    [frame {:ids ids :viewport-key vk}
     [text-size ids vk {}]
     [wide-divider]
     [color-picker ids vk {:tooltip (if (= :hide head-deco) "Table color" "Header color")
                           :fill-fn (fn [theme color] (red.color/tint (theme.model/csscol theme color) 0.3))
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
                                    (do (flow/dispatch :common.table.head.state.deco/set-style-decos ids head table)
                                            (flow/dispatch :common.table.state.undo/reg-checkpoint :undo/set-table-style)))}]))
           heads)
     [more-buttons ids vk]]))
