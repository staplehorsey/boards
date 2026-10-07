(ns common.table.state.order
  "Putting a table's rows or columns in another order: the idx keys that sort
  items between their neighbours, the order the ids come to when a block of
  them is moved, and the new keys of the moved block. Original: the order
  helpers of common.table.reorder.* and the table's row and column
  operations (main.js:335180-336170, 467850)."
  (:require [items.state :as items]
            [uni.core.str-index :as str-index]))

(defn idx-between [db ids index]
  (let [idx-of (fn [id] (get-in (items/get-item db id) [:data :idx]))]
    (str-index/key-between (when (pos? index) (idx-of (nth ids (dec index))))
                           (when (< index (count ids)) (idx-of (nth ids index))))))

(defn moved-order
  "The ids `all` with the block `moved` (adjacent ones, in order) put back
  at place `target` among the others; nil when that leaves the order as it is."
  [all moved target]
  (let [gone (set moved)
        others (vec (remove gone all))
        order (vec (concat (take target others) moved (drop target others)))]
    (when (not= order (vec all)) order)))

(defn reindexed
  "Gives the items of `ids` (in the new order, `old` the order they had) idx
  keys that sort in that order, changing only those of the moved block.
  `idx-of` and `set-idx` read and write an id's key."
  [db order moved idx-of set-idx]
  (let [moved? (set moved)
        n (count order)
        start (first (keep-indexed (fn [i id] (when (moved? id) i)) order))
        before (when (pos? start) (idx-of db (nth order (dec start))))
        after (let [j (+ start (count moved))] (when (< j n) (idx-of db (nth order j))))]
    (second (reduce (fn [[prev db] id]
                      (let [k (str-index/key-between prev after)]
                        [k (set-idx db id k)]))
                    [before db] moved))))
