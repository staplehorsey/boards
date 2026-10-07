(ns board.object.spatial-test
  (:require [board.object.state.spatial :as spatial]
            [cljs.test :refer [deftest is]]))

(defn- obj [id x y w h] {:item-id id :data {:rect {:x x :y y :width w :height h}}})

(defn- indexed [& os]
  [(reduce spatial/add (spatial/empty-index) os) (into {} (map (juxt :item-id identity)) os)])

(defn- ids [objects] (set (map :item-id objects)))

(deftest finds-what-is-near-a-point
  (let [[index objects] (indexed (obj :a 0 0 100 100) (obj :b 5000 5000 100 100) (obj :c 300 0 100 100))]
    (is (= #{:a :c} (ids (spatial/near index objects {:x 150 :y 50} 200))))
    (is (= #{:b} (ids (spatial/near index objects {:x 5050 :y 5050} 10))))
    (is (= #{} (ids (spatial/near index objects {:x 2500 :y 2500} 10))))))

(deftest what-is-moved-is-found-where-it-is-now
  (let [[index objects] (indexed (obj :a 0 0 100 100))
        moved (obj :a 4000 4000 100 100)
        index (spatial/add index moved)
        objects {:a moved}]
    (is (= #{} (ids (spatial/near index objects {:x 50 :y 50} 10))))
    (is (= #{:a} (ids (spatial/near index objects {:x 4050 :y 4050} 10))))
    (is (= 1 (count (:where index))) "once")))

(deftest what-is-removed-is-gone
  (let [[index objects] (indexed (obj :a 0 0 100 100) (obj :b 0 0 100 100))
        index (spatial/remove-id index :a)]
    (is (= #{:b} (ids (spatial/near index objects {:x 50 :y 50} 10))) "the object map is the caller's")
    (is (nil? (get-in index [:where :a])))
    (is (= {[0 0] #{:b}} (:cells index)))))

(deftest large-and-rectless-objects-are-in-every-answer
  (let [[index objects] (indexed (obj :big -50000 -50000 100000 100000) {:item-id :none :data {}} (obj :far 90000 90000 10 10))]
    (is (= #{:big :none} (ids (spatial/near index objects {:x 0 :y 0} 10))))))

(deftest an-object-spanning-cells-is-found-from-each
  (let [[index objects] (indexed (obj :wide 0 0 1000 50))]
    (is (= #{:wide} (ids (spatial/near index objects {:x 900 :y 20} 5))))
    (is (= #{:wide} (ids (spatial/near index objects {:x 10 :y 20} 5))))))
