(ns uni.core.vindex
  "An ordered index of ids by fractional order keys.

  Order keys are vectors of integers compared lexicographically, with a
  shorter key sorting before its extensions: [1] < [1 3] < [2]. A new key can
  always be made between two neighbours without renumbering others, which is
  how folder children and board objects keep a stable user-defined order.

      {:ids  (sorted order-key -> id)
       :keys {id -> order-key}}"
  (:require [clojure.data.avl :as avl]))

(defn compare-keys
  "Orders order keys: element-wise, then by length."
  [a b]
  (if (and (sequential? a) (sequential? b))
    (let [na (count a) nb (count b)]
      (if (= na nb)
        (compare a b)
        (let [n (min na nb)
              pa (subvec a 0 n)
              pb (subvec b 0 n)]
          (if (= pa pb) (compare na nb) (compare pa pb)))))
    0))

(defrecord VIndex [ids keys])

(extend-protocol IPrintWithWriter
  VIndex
  (-pr-writer [index writer opts]
    (-write writer "#vindex ")
    (-pr-writer (into {} (map (fn [[k id]] [id k])) (:ids index)) writer opts)))

(defn empty-index [] (->VIndex (avl/sorted-map-by compare-keys) {}))

(defn key-of [index id] (get-in index [:keys id]))
(defn id-at [index key] (get-in index [:ids key]))

(defn key-between
  "A key strictly between `before` and `after` (either may be nil, for the
  ends). Prefers short keys: after [3] comes [4]; between [3] and [4], [3 1]."
  [before after]
  (cond
    (nil? after) [(inc (or (first before) 0))]
    (nil? before) [(dec (first after))]
    (pos? (compare-keys before after)) [(inc (first before))]
    :else (loop [i 0]
            (if-let [b (get before i)]
              (let [candidate (inc b)
                    a (get after i)]
                (if (or (nil? a) (< candidate a))
                  (conj (subvec before 0 i) candidate)
                  (recur (inc i))))
              (if-let [a (get after i)]
                (conj (subvec before 0 i) (dec a))
                (conj (subvec before 0 i) 1))))))

(defn assoc-id
  "Places `id` at `key`. Throws if another id already holds that key."
  [index id key]
  (let [index (or index (empty-index))
        holder (id-at index key)]
    (when (and holder (not= holder id))
      (throw (js/Error. (str "Attempting to associate ID to a key that is already associated to another ID. ID: "
                             id " Key: " key " Stored ID: " holder))))
    (if holder
      index
      (let [previous (key-of index id)]
        (-> (cond-> index previous (update :ids dissoc previous))
            (assoc-in [:ids key] id)
            (assoc-in [:keys id] key))))))

(defn dissoc-id [index id]
  (let [index (or index (empty-index))]
    (if-let [key (key-of index id)]
      (-> index (update :ids dissoc key) (update :keys dissoc id))
      index)))

(defn- nearest-key [index test key]
  (first (avl/nearest (:ids index) test key)))

(defn key-before [index key] (nearest-key index < key))
(defn key-after [index key] (nearest-key index > key))

(defn ids-between
  "Ids whose keys lie between the keys of `id-a` and `id-b`, inclusive."
  [index id-a id-b]
  (let [a (key-of index id-a) b (key-of index id-b)]
    (when (and a b)
      (let [[lo hi] (if (pos? (compare-keys a b)) [b a] [a b])]
        (vals (avl/subrange (:ids index) >= lo <= hi))))))

(defn key-before-key
  "A new key just before `key`."
  [index key]
  (key-between (key-before index key) key))

(defn key-after-key
  "A new key just after `key`."
  [index key]
  (key-between key (key-after index key)))

(defn free-key
  "The key `id` takes when it comes with `key`: `key` itself, unless another
  id holds it; then a new key just after it when `id` sorts after that id,
  else just before. Two people who made the same key at once (two notes
  added together, both brought to the front) end in the same order
  everywhere. Original: uOb."
  [index id key]
  (let [other (id-at index key)]
    (cond (or (nil? other) (= other id)) key
          (pos? (compare (str id) (str other))) (key-after-key index key)
          :else (key-before-key index key))))

;; The original probes with the 32-bit integer bounds.
(defn last-key [index] (nearest-key index < [2147483647]))
(defn first-key [index] (nearest-key index > [-2147483648]))

(defn key-at-end
  "A new key after every existing key."
  [index]
  (key-between (last-key index) nil))

(defn key-at-start
  "A new key before every existing key."
  [index]
  (key-between nil (first-key index)))

(defn ordered-ids [index] (vals (:ids index)))
