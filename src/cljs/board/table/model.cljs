(ns board.table.model
  "A table: its geometry (rows and columns of cells with 2px between them),
  how many of them a dragged size makes, and the items it is made of. A
  table is a :fresh-table object that shows a :tb-head item (the columns,
  with their widths) and :tb-row items (the rows, with the text of their
  cells). Original: the table model (zGc, xGc, hyc and the :tb-head/:tb-row
  items; main.js:253290-253530, 499900-500000)."
  (:require [app.transit :as transit]
            [uni.core.str-index :as str-index]))

(def gap "The space between cells." 2)
(def margin "Round the cells." 1)
(def cell-height "A row's smallest height." 38)
(def column-width "A column's width in a new table." 94)
(def cell-padding-x 12)
(def cell-padding-y 7)

(defn grid-size
  "How many columns and rows a table dragged out to `width` by `height`
  has: a column takes at least 96, a row 40."
  [width height]
  {:cols (max 1 (js/Math.floor (/ width (+ column-width gap))))
   :rows (max 1 (js/Math.floor (/ height (+ cell-height gap))))})

(defn column-widths
  "The widths of `n` columns that fill a table `width` wide."
  [n width]
  (vec (repeat n (/ (- width (* 2 margin) (* gap (dec n))) n))))

(defn positions
  "The start of each of a sequence of sizes laid out with the gap between
  them, and the length they take up in all."
  [sizes]
  (let [starts (vec (reductions (fn [at size] (+ at size gap)) margin (butlast sizes)))]
    [starts (+ (last starts) (last sizes) margin)]))

(defn new-ids [n] (vec (repeatedly n random-uuid)))

(defn new-grid
  "The columns and rows of a new table `width` by `height`: the ids in
  order, with the positions and sizes of each. Reuses the leading ids of
  `old` ({:col-ids :row-ids}) so a table being dragged keeps its ids."
  [width height old]
  (let [{:keys [cols rows]} (grid-size width height)
        take-ids (fn [ids n] (let [ids (vec (take n ids))] (into ids (new-ids (- n (count ids))))))
        col-ids (take-ids (:col-ids old) cols)
        row-ids (take-ids (:row-ids old) rows)
        widths (column-widths cols width)
        heights (vec (repeat rows cell-height))
        [xs width] (positions widths)
        [ys height] (positions heights)]
    {:col-ids col-ids :row-ids row-ids
     :cols (zipmap col-ids (map (fn [x w] {:x x :width w}) xs widths))
     :rows (zipmap row-ids (map (fn [y h] {:y y :height h}) ys heights))
     :width width :height height}))

(defn ordered-ids
  "The ids of `by-id` ({id {:x or :y …}}) in the order they lie in."
  [by-id k]
  (mapv key (sort-by (comp k val) by-id)))

(defn new-items
  "The head and row items of a table object added to board `board-id`."
  [object board-id]
  (let [{:keys [head-id cols rows]} (:data object)
        col-ids (ordered-ids cols :x)
        row-ids (ordered-ids rows :y)
        item (fn [id type data]
               {:item-id id :parent-id board-id :item-type type :access :readwrite :owned? true
                :created (transit/now) :data data})
        keys-for (fn [ids] (second (reduce (fn [[prev out] id]
                                             (let [k (str-index/key-between prev nil)]
                                               [k (conj out [id k])]))
                                           [nil []] ids)))]
    (into [(item head-id :tb-head
                 {:cols (into {} (map (fn [[id k]] [id {:idx k :width (get-in cols [id :width])}]) (keys-for col-ids)))
                  :head-style {:deco :outline} :order [1] :v 91})]
          (map (fn [[id k]] (item id :tb-row {:head-id head-id :idx k :order [1] :v 91}))
               (keys-for row-ids)))))
