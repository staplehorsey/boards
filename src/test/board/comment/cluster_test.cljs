(ns board.comment.cluster-test
  (:require [board.comment.cluster :as cluster]
            [cljs.test :refer [deftest is testing]]))

(defn- head [id x y & [object-id]] {:id id :pos {:x x :y y} :object-id object-id})

(deftest badges-far-apart-make-no-cluster
  (is (= [] (cluster/clusters [(head :a 0 0) (head :b 500 0) (head :c 0 500)] 1 (constantly nil)))))

(deftest overlapping-badges-make-a-cluster-at-their-centre
  (let [[c :as cs] (cluster/clusters [(head :a 0 0) (head :b 30 0) (head :c 900 900)] 1 (constantly nil))]
    (is (= 1 (count cs)))
    (is (= #{:a :b} (:ids c)))
    (is (= {:x 15 :y 0} (:pos c)))
    (is (= c (cluster/cluster-of cs :a)))
    (is (nil? (cluster/cluster-of cs :c)))))

(deftest nearness-is-in-pixels-so-it-follows-the-zoom
  (testing "badges 150 board units apart overlap at zoom 2 (50%) but not at zoom 1"
    (is (empty? (cluster/clusters [(head :a 0 0) (head :b 150 0)] 1 (constantly nil))))
    (is (= 1 (count (cluster/clusters [(head :a 0 0) (head :b 150 0)] 2 (constantly nil)))))))

(deftest zoomed-in-past-200-percent-nothing-clusters-freely
  (is (empty? (cluster/clusters [(head :a 0 0) (head :b 1 0)] 0.5 (constantly nil)))))

(deftest threads-on-one-object-cluster-at-its-anchor
  (let [heads [(head :a 1000 1000 :o) (head :b 2000 2000 :o) (head :c 5000 0 :p)]
        [c :as cs] (cluster/clusters heads 0.4 {:o {:x 10 :y 20} :p {:x 5000 :y 0}})]
    (is (= 1 (count cs)))
    (is (= #{:a :b} (:ids c)))
    (is (= :o (:object-id c)))
    (is (= {:x 10 :y 20} (:pos c)))))

(deftest near-clusters-merge
  (let [heads [(head :a 0 0 :o) (head :b 0 0 :o) (head :c 200 0 :p) (head :d 200 0 :p)]
        anchors {:o {:x 0 :y 0} :p {:x 200 :y 0}}]
    (is (= 2 (count (cluster/clusters heads 1 anchors))))
    (let [merged (cluster/clusters heads 4 anchors)]
      (is (= 1 (count merged)))
      (is (= #{:a :b :c :d} (:ids (first merged)))))))

(deftest cluster-ids-follow-what-is-in-them
  (is (= (:id (cluster/make-cluster {:x 0 :y 0} [:a :b] :o)) (:id (cluster/make-cluster {:x 9 :y 9} [:b :a] :o))))
  (is (not= (:id (cluster/make-cluster {:x 0 :y 0} [:a :b] :o)) (:id (cluster/make-cluster {:x 0 :y 0} [:a :c] :o)))))

(deftest an-expanded-cluster-is-a-column
  (is (= {:x 100 :y 100} (cluster/expanded-position {:x 100 :y 100} 0 1)))
  (is (= {:x 100 :y 144} (cluster/expanded-position {:x 100 :y 100} 1 1)))
  (is (= {:x 100 :y 188} (cluster/expanded-position {:x 100 :y 100} 2 1))))

(deftest collapsed-avatars-sit-on-a-ring
  (let [[a b] (cluster/avatar-positions {:x 0 :y 0} 2 10)]
    (is (< (js/Math.abs (- 10 (:x a))) 1e-9))
    (is (< (js/Math.abs (+ 10 (:x b))) 1e-9)))
  (is (= 3 (count (cluster/avatar-positions {:x 0 :y 0} 5 10)))))
