(ns page.table.model
  "A table in a doc as the original stores it: a :tb-head item under the doc,
  whose :data :block says where the table sits ({:parent-id <doc> :tag :table
  :idx ...}), with the columns (their width and order, :cols {id {:width :idx}})
  and the head and table styles; and a :tb-row item under the doc for each row
  (:head-id, :idx and the cells: {col-id {:blocks {block-id block} :marks #{}}}).
  The doc's editor takes the head as a block of its content. Original:
  page.table.model (insert-table) and page.table.state/insert-table."
  (:require [app.transit :as transit]
            [uni.core.str-index :as str-index]))

(def content-width
  "How wide a doc's text is (--ideal-text-width), which a new table fills."
  700)

(def gap "The space between two columns." 1)
(def padding "The space round the cells." 0.5)

(defn column-width
  "How wide each of `n` columns is in a table that fills the doc's text (the
  table is a pixel narrower than that, as the original draws it)."
  [n]
  (/ (- content-width 1 (* 2 padding) (* gap (dec n))) n))

(defn head? [item]
  (and (= :tb-head (:item-type item)) (map? (get-in item [:data :block]))))

(defn row? [item] (= :tb-row (:item-type item)))

(defn live? [item] (not (:deleted item)))

(defn heads
  "The tables among `children` (a map of the doc's items) that are not deleted."
  [children]
  (filter #(and (head? %) (live? %) (not (get-in % [:data :removed]))) (vals children)))

(defn rows-of
  "The rows of table `head-id` among `children`, in order."
  [children head-id]
  (->> (vals children)
       (filter #(and (row? %) (live? %) (= head-id (get-in % [:data :head-id]))))
       (sort-by #(str (get-in % [:data :idx])))))

(defn col-ids
  "The column ids of table `head`, in order."
  [head]
  (->> (get-in head [:data :cols])
       (sort-by (comp str :idx val))
       (mapv key)))

(def row-height-min "A row of one line." 37)

(defn- item [id type doc data]
  {:item-id id :parent-id (:item-id doc) :item-type type
   :access (or (:access doc) :readwrite) :owned? (if (contains? doc :owned?) (:owned? doc) true)
   :created (transit/now)
   :data data})

(defn new-row
  "A row of table `head-id` in doc `doc`, sitting at `idx` among the rows."
  [doc head-id idx]
  (item (random-uuid) :tb-row doc {:v 91 :head-id head-id :idx idx :block {:idx (str-index/with-site "2")} :height row-height-min}))

(defn new-table
  "The items of a new table of `n-cols` by `n-rows` in doc `doc`, sitting at
  `idx` (the head first, then the rows). The header's first cell is bold.
  Original: insert-table."
  [doc idx n-cols n-rows]
  (let [head-id (random-uuid)
        cols (vec (repeatedly n-cols random-uuid))
        col-idxs (rest (reductions (fn [prev _] (str-index/key-between prev nil)) nil cols))
        row-idxs (rest (reductions (fn [prev _] (str-index/key-between prev nil)) nil (range n-rows)))
        width (column-width n-cols)]
    (into [(item head-id :tb-head doc
                 {:head-style {:deco :outline :color :silver}
                  :cols (into {} (map (fn [c k] [c {:width width :idx k}]) cols col-idxs))
                  :v 91
                  :block {:parent-id (:item-id doc) :tag :table :idx idx}})]
          (map-indexed (fn [i k]
                         (cond-> (new-row doc head-id k)
                           (zero? i) (assoc-in [:data :cells]
                                               {(first cols) {:blocks {(first cols) {:tag :p :idx (str-index/with-site "12") :content []}}
                                                              :marks #{:b}}})))
                       row-idxs))))

(defn row-height
  "How high row `row` was last measured: what it stores (:height), else a row of
  one line."
  [row]
  (or (:height (:data row)) row-height-min))

(defn engine-table
  "Table `head` of a doc, with its rows among `children`, as the table engine
  takes a table: an object of type :fresh-table whose :data has the columns
  (:x and :width) and rows (:y and :height) laid out as the doc draws them, in
  the table's own coordinates (its top left is 0, 0). A column is as wide as it
  is stored and a gap from the next; a row is a line taller than it is stored
  and follows the one before it."
  [head children]
  (let [col-ids (col-ids head)
        rows (rows-of children (:item-id head))
        widths (map #(get-in head [:data :cols % :width]) col-ids)
        heights (map (comp inc row-height) rows)
        place (fn [sizes gap] (reductions (fn [at size] (+ at size gap)) padding sizes))
        xs (place widths gap)
        ys (place heights 0)
        width (+ 1 (reduce + widths) (* gap (dec (count widths))) (* 2 padding))]
    {:item-id (:item-id head) :parent-id (:parent-id head) :item-type :object
     :data {:object-type :fresh-table :head-id (:item-id head) :in-doc? true
            :rect {:x 0 :y 0 :width width :height (+ (reduce + heights) (* 2 padding))}
            :cols (into {} (map (fn [c x w] [c {:x x :width w}]) col-ids xs widths))
            :rows (into {} (map (fn [r y h] [(:item-id r) {:y y :height h}]) rows ys heights))}}))
