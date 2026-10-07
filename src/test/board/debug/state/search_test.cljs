(ns board.debug.state.search-test
  (:require [board.debug.state.search :as search]
            [cljs.test :refer [deftest is]]))

(defn- o [id x y text & [parent]]
  [id {:item-id id :text text
       :data (cond-> {:rect {:x x :y y :width 100 :height 50}} parent (assoc :parent-object-id parent))}])

(defn- chunk-of [& os] (#'search/make-chunk (into {} os)))

(deftest a-chunk-is-bounded-by-its-objects
  (is (= {:x 0 :y 0 :width 400 :height 150}
         (:rect (chunk-of (o :a 0 0 "a") (o :b 300 100 "b"))))))

(deftest a-small-chunk-stays-whole-and-a-large-one-splits-left-from-right
  (let [c (chunk-of (o :a 0 0 "aaaa") (o :b 100 0 "bbbb") (o :c 1000 0 "cccc") (o :d 1100 0 "dddd"))
        parts (search/split c 8)]
    (is (= 2 (count parts)))
    (is (= #{:a :b} (set (keys (:objects (first parts))))))
    (is (= #{:c :d} (set (keys (:objects (second parts))))))
    (is (= 1 (count (search/split (chunk-of (o :a 0 0 "x")) 1))) "one object can't be divided")))

(deftest children-stay-with-their-parent
  (let [c (chunk-of (o :p 0 0 "parent") (o :k 10 10 "kid" :p) (o :q 2000 0 "other"))
        parts (search/split c 6)]
    (is (= #{:p :k} (set (keys (:objects (first parts))))))
    (is (= #{:q} (set (keys (:objects (second parts))))))))

(deftest the-text-reads-in-the-order-things-lie
  (let [c (chunk-of (o :b 500 0 "second") (o :a 0 0 "first") (o :k 0 400 "kid of first" :a))]
    (is (= "first\n\nkid of first\n\nsecond" (search/chunk-text c)))))
