(ns board.group.state-test
  (:require [board.group.state :as group]
            [cljs.test :refer [deftest is]]))

(defn- note [id x y w h & [parent]]
  {:item-id id :parent-id :board :item-type :object
   :data (cond-> {:object-type :simple-note :rect {:x x :y y :width w :height h}}
           parent (assoc :parent-object-id parent))})

(def ^:private items
  (let [os [(note :big 0 0 2000 1500)
            (note :a 100 100 300 300)
            (note :b 2600 100 300 300)
            (note :c 150 150 40 40)
            (note :far 5000 5000 100 100)]]
    (into {} (map (juxt :item-id identity)) os)))

(deftest the-index-gives-the-parents-the-scan-does
  (let [index (group/candidate-index items)]
    (doseq [[id o] items]
      (is (= (group/calc-parent-id items o)
             (group/calc-parent-id items o :index index))
          (str id)))
    (is (some? (group/calc-parent-id items (items :c) :index index)) "it lies in a note")))

(deftest the-index-spans-cells
  (let [wide (note :wide 0 0 3000 100)
        inside (note :in 2100 10 50 50)
        items (into {} (map (juxt :item-id identity)) [wide inside])]
    (is (= :wide (group/calc-parent-id items inside :index (group/candidate-index items))))))

(defn- obj [id type x y w h order & [parent]]
  {:item-id id :parent-id :board :item-type :object
   :data (cond-> {:object-type type :rect {:x x :y y :width w :height h} :order [order]}
           parent (assoc :parent-object-id parent))})

(defn- table [& os] (into {} (map (juxt :item-id identity)) os))

(deftest an-overlay-hides-what-lies-under-it-from-auto-grouping
  (let [sticky (obj :sticky :simple-note 0 0 500 500 1)
        overlay (obj :overlay :w-overlay 0 0 500 500 2)
        child (obj :child :simple-note 100 100 50 50 3)
        items (table sticky overlay child)]
    (is (nil? (group/calc-parent-id items child)) "the sticky is under the overlay")
    (is (= :sticky (group/calc-parent-id (table sticky child) child)) "without the overlay it takes the child")))

(deftest an-overlay-lets-frames-under-it-take-children
  (let [frame (obj :frame :frame 0 0 500 500 1)
        overlay (obj :overlay :w-overlay 0 0 500 500 2)
        child (obj :child :simple-note 100 100 50 50 3)]
    (is (= :frame (group/calc-parent-id (table frame overlay child) child)))))

(deftest an-object-with-the-rect-of-another-does-not-go-in-it
  (let [a (obj :a :simple-note 0 0 100 100 1)
        b (obj :b :simple-note 0 0 100 100 2)]
    (is (nil? (group/calc-parent-id (table a b) b)))
    (is (= :frame (group/calc-parent-id (table (obj :frame :frame 0 0 100 100 1) b) b)) "a frame takes it")))

(deftest frames-go-in-frames-only
  (let [shape (obj :shape :shape 0 0 500 500 1)
        frame (obj :f :frame 100 100 50 50 2)]
    (is (nil? (group/calc-parent-id (table shape frame) frame)))
    (is (= :outer (group/calc-parent-id (table (obj :outer :frame 0 0 500 500 1) frame) frame)))))

(deftest what-takes-children
  (is (true? (group/auto-group? (obj :a :mindmap 0 0 1 1 1))))
  (is (false? (group/auto-group? (obj :a :link 0 0 1 1 1))))
  (is (true? (group/auto-group? (assoc-in (obj :a :link 0 0 1 1 1) [:data :snapshot] {:url "x"}))))
  (is (false? (group/auto-group? (obj :a :text 0 0 1 1 1)))))

(defn- shape [id type x y w h order]
  {:item-id id :parent-id :board :item-type :object
   :data {:object-type type :rect {:x x :y y :width w :height h} :order [order]}})

(deftest an-overlay-hides-what-is-under-it-from-taking-children-but-frames
  (let [child (shape :child :text 120 120 20 20 9)
        note (shape :note :simple-note 0 0 400 400 1)
        overlay (shape :overlay :w-overlay 50 50 300 300 2)
        items (fn [& os] (into {} (map (juxt :item-id identity)) (conj os child)))]
    (is (= :note (group/calc-parent-id (items note) child)) "alone, the note takes it")
    (is (nil? (group/calc-parent-id (items note overlay) child)) "an overlay above the note hides it")
    (is (= :frame (group/calc-parent-id (items note overlay (shape :frame :frame 0 0 400 400 0)) child))
        "a frame under the overlay still takes it")
    (is (= :note (group/calc-parent-id (items note (shape :overlay :w-overlay 50 50 300 300 0)) child))
        "an overlay under the note leaves it")))
