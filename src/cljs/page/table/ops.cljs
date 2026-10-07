(ns page.table.ops
  "What can be done to the rows and columns of a table in a doc: the same
  operations as a board's table (board.table.ops), on the items the doc keeps:
  a row is a :tb-row item, the columns are in the head's :cols. The table is
  drawn from them (page.table.model/engine-table), so there is nothing to draw
  again. Original: the table's row and column operations on a doc's table
  (page.table.state, common.table.state.ops; main.js:335180-336170)."
  (:require [app.transit :as transit]
            [board.object.state.upd :as upd]
            [clojure.string :as str]
            [common.table.state.order :as order]
            [editor.core.model.nodes :as nodes]
            [items.state :as items]
            [page.table.model :as model]
            [uni.core.str-index :as str-index]))

(def min-column-width 30)

(defn- save [db item] (upd/update-object db item))

(defn- rows-of [db head]
  (model/rows-of (items/children db (:parent-id head)) (:item-id head)))

(defn header-shown?
  "Whether the first row of table `head` is its header."
  [head]
  (not= :hide (get-in head [:data :head-style :deco])))

(defn insert-row
  "A row at place `index` (0 puts it first) of table `id`."
  [db id index]
  (let [head (items/get-item db id)
        ids (mapv :item-id (rows-of db head))
        doc (items/get-item db (:parent-id head))]
    (save db (model/new-row doc id (order/idx-between db ids index)))))

(defn insert-column
  "A column at place `index` of table `id`, as wide as its neighbour."
  [db id index]
  (let [head (items/get-item db id)
        col-ids (model/col-ids head)
        cols (get-in head [:data :cols])
        idx (str-index/key-between (when (pos? index) (get-in cols [(nth col-ids (dec index)) :idx]))
                                   (when (< index (count col-ids)) (get-in cols [(nth col-ids index) :idx])))
        width (or (get-in cols [(nth col-ids (max 0 (dec index)) nil) :width]) (model/column-width (count col-ids)))]
    (save db (assoc-in head [:data :cols (random-uuid)] {:idx idx :width width}))))

(defn remove-rows
  "The rows `row-ids` of table `id` are deleted; the header row and the last
  row stay."
  [db id row-ids]
  (let [head (items/get-item db id)
        rows (rows-of db head)
        keep-first (when (header-shown? head) (:item-id (first rows)))
        removable (->> row-ids (remove #(= % keep-first)) (take (dec (count rows))))]
    (reduce (fn [db row-id] (save db (assoc (items/get-item db row-id) :deleted (transit/now))))
            db removable)))

(defn remove-columns
  "The columns `col-ids` of table `id` are removed; the last column stays."
  [db id col-ids]
  (let [head (items/get-item db id)
        removable (take (dec (count (model/col-ids head))) col-ids)]
    (if (empty? removable)
      db
      (reduce (fn [db row] (save db (update-in row [:data :cells] #(apply dissoc % removable))))
              (save db (update-in head [:data :cols] #(apply dissoc % removable)))
              (filter #(some (set (keys (get-in % [:data :cells]))) removable) (rows-of db head))))))

(defn- sort-key [text]
  (let [n (js/parseFloat text)]
    (if (js/isNaN n) [1 (str/lower-case text)] [0 n])))

(defn- column-text [row col-id]
  (apply str (map (comp nodes/text :content val)
                  (sort-by (comp str :idx val) (get-in row [:data :cells col-id :blocks])))))

(defn sort-rows
  "The body rows of table `id` ordered by the text of column `col-id`."
  [db id col-id descending?]
  (let [head (items/get-item db id)
        rows (rows-of db head)
        body (if (header-shown? head) (rest rows) rows)
        sorted (cond-> (vec (sort-by (comp sort-key #(column-text % col-id)) body)) descending? rseq)
        idxs (map #(get-in % [:data :idx]) body)]
    (reduce (fn [db [row idx]] (save db (assoc-in row [:data :idx] idx)))
            db (map vector sorted idxs))))

(defn equalize-columns
  "The columns of table `id` all as wide as each other."
  [db id]
  (let [head (items/get-item db id)
        col-ids (model/col-ids head)
        widths (map #(get-in head [:data :cols % :width]) col-ids)
        width (/ (reduce + widths) (count col-ids))]
    (save db (reduce #(assoc-in %1 [:data :cols %2 :width] width) head col-ids))))

(defn move-columns
  "The columns `col-ids` (adjacent, in order) of table `id` put at place
  `target` among the other columns; the new order of the columns, or nil when
  it is as it was."
  [db id col-ids target]
  (let [head (items/get-item db id)
        all (model/col-ids head)]
    (if-let [new-order (order/moved-order all col-ids target)]
      [(order/reindexed db new-order col-ids
                        (fn [db c] (get-in (items/get-item db id) [:data :cols c :idx]))
                        (fn [db c k] (save db (assoc-in (items/get-item db id) [:data :cols c :idx] k))))
       new-order]
      [db nil])))

(defn move-rows
  "The rows `row-ids` (adjacent, in order) of table `id` put at place `target`
  among the other rows; the new order of the rows, or nil when it is as it
  was."
  [db id row-ids target]
  (let [all (mapv :item-id (rows-of db (items/get-item db id)))]
    (if-let [new-order (order/moved-order all row-ids target)]
      [(order/reindexed db new-order row-ids
                        (fn [db r] (get-in (items/get-item db r) [:data :idx]))
                        (fn [db r k] (save db (assoc-in (items/get-item db r) [:data :idx] k))))
       new-order]
      [db nil])))

(defn resize-column
  "Column `col-id` of table `id` `width` wide: with `lock?` the table keeps its
  width, the last column giving way."
  [db id col-id width lock?]
  (let [head (items/get-item db id)
        width (max min-column-width width)
        old (get-in head [:data :cols col-id :width])
        last-id (last (model/col-ids head))
        delta (- width old)]
    (if (zero? delta)
      db
      (save db (cond-> (assoc-in head [:data :cols col-id :width] width)
                 (and lock? (not= col-id last-id))
                 (update-in [:data :cols last-id :width] #(max min-column-width (- % delta))))))))
