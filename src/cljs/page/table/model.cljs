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

(def gap "The space between cells." 1)
(def padding "The space round the cells." 0.5)

(defn column-width
  "How wide each of `n` columns is in a table that fills the doc's text."
  [n]
  (/ (- content-width (* 2 padding) (* gap (dec n)) 1) n))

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

(defn- item [id type doc data]
  {:item-id id :parent-id (:item-id doc) :item-type type
   :access (or (:access doc) :readwrite) :owned? (if (contains? doc :owned?) (:owned? doc) true)
   :created (transit/now)
   :data data})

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
                         (item (random-uuid) :tb-row doc
                               (cond-> {:v 91 :head-id head-id :idx k :block {:idx "2"} :height 37}
                                 (zero? i) (assoc :cells {(first cols) {:blocks {(first cols) {:tag :p :idx "12" :content []}}
                                                                        :marks #{:b}}}))))
                       row-idxs))))
