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

(defn- ordered [o order] (assoc-in o [:data :order] [order]))

(deftest an-overlay-hides-what-lies-under-it-from-auto-grouping
  (let [panel (ordered (note :panel 0 0 500 500) 1)
        overlay (-> {:item-id :overlay :parent-id :board :item-type :object
                     :data {:object-type :w-overlay :rect {:x 0 :y 0 :width 500 :height 500}}}
                    (ordered 2))
        above (ordered (note :above 0 0 500 500) 3)
        child (ordered (note :child 100 100 50 50) 4)
        build (fn [& os] (into {} (map (juxt :item-id identity)) os))]
    (is (= :panel (group/calc-parent-id (build panel child) child)) "no overlay: it joins the panel")
    (is (nil? (group/calc-parent-id (build panel overlay child) child)) "the overlay is over the panel: it joins nothing")
    (is (= :above (group/calc-parent-id (build panel overlay above child) child)) "what is over the overlay still takes it")
    (let [items (build panel overlay child)]
      (is (nil? (group/calc-parent-id items child :index (group/candidate-index items))) "the index knows the overlay"))))
