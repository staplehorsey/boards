(ns board.clipboard.apps.build-test
  (:require [board.clipboard.apps.build :as build]
            [cljs.test :refer [deftest is testing]]))

(defn- blocks [content]
  (mapv (fn [b] [(:tag b) (:indent b) (:content b)]) (sort-by :idx (vals content))))

(deftest text-of-lines-is-a-block-a-line
  (is (= [[:p nil ["one"]] [:p nil []] [:p nil ["two"]]]
         (blocks (build/lines-content "one\n\ntwo")))))

(deftest a-list-after-text-lies-one-level-in
  (let [list-after-text #'build/indent-lists-after-text]
    (is (= [[:p nil] [:ul 1] [:ul 2] [:ol 1] [:p nil]]
           (mapv (juxt :tag :indent)
                 (list-after-text [{:tag :p} {:tag :ul :indent 0} {:tag :ul :indent 1} {:tag :ol :indent 0} {:tag :p}]))))
    ;; A list the text starts with stays, and one after the first list's text is one in again.
    (is (= [[:ul nil] [:p nil] [:ul 1]]
           (mapv (juxt :tag :indent)
                 (list-after-text [{:tag :ul} {:tag :p} {:tag :ul}]))))))

(deftest text-size-is-the-nearest-the-object-has
  (is (= :l1 (build/font-size-key {:data {:object-type :text}} 24)))
  (is (= :l3 (build/font-size-key {:data {:object-type :text}} 64)))
  (is (= :l2 (build/font-size-key {:data {:object-type :simple-note}} 64)))
  (is (nil? (build/font-size-key {:data {:object-type :text}} 0)))
  (is (nil? (build/font-size-key {:data {:object-type :text}} nil))))

(deftest points-rect-encloses-the-points
  (is (= {:x 1 :y 2 :width 9 :height 8} (build/points-rect [{:x 1 :y 2} {:x 10 :y 10} {:x 5 :y 4}])))
  (is (nil? (build/points-rect []))))

(deftest a-quarter-turn-swaps-the-sides-about-the-center
  (is (= {:angle 0 :rect {:x 0 :y 0 :width 10 :height 4}} (build/quarter-turned {:rect {:x 0 :y 0 :width 10 :height 4} :angle 40})))
  (is (= {:angle 90 :rect {:x 3 :y -3 :width 4 :height 10}} (build/quarter-turned {:rect {:x 0 :y 0 :width 10 :height 4} :angle 50})))
  (is (= {:angle 180 :rect {:x 0 :y 0 :width 10 :height 4}} (build/quarter-turned {:rect {:x 0 :y 0 :width 10 :height 4} :angle 180})))
  (is (= {:angle 270 :rect {:x 3 :y -3 :width 4 :height 10}} (build/quarter-turned {:rect {:x 0 :y 0 :width 10 :height 4} :angle -90})))
  (is (= 240.000004 (get-in (build/quarter-turned {:rect {:x 0 :y 0 :width 240.00000412 :height 1} :angle 0}) [:rect :width]))))

(defn- obj
  ([id type] (obj id type nil))
  ([id type rect] [id {:item-id id :data (cond-> {:object-type type} rect (assoc :rect rect))}]))

(deftest nested-objects-lie-in-their-nearest-owner
  (let [objects (into {} [(obj :g :group) (obj :f :frame {:x 0 :y 0 :width 500 :height 500})
                          (obj :a :text {:x 10 :y 10 :width 20 :height 20}) (obj :b :text {:x 50 :y 40 :width 10 :height 10})
                          (obj :c :text {:x 300 :y 300 :width 10 :height 10})])
        parents {:a :g :b :g :g :f :c :hidden :hidden :f}
        out (build/nest objects [:f :g :a :b :c] parents)]
    (is (= [:f :g :a :b :c] (map :item-id out)))
    (testing "a group is as big as what it holds"
      (is (= {:x 10 :y 10 :width 50 :height 40} (get-in (second out) [:data :rect]))))
    (testing "what has an owner with an object lies in it, through what has none"
      (is (= [nil :f :g :g :f] (map #(get-in % [:data :parent-object-id]) out))))))

(deftest a-group-that-holds-nothing-is-left-out
  (let [objects (into {} [(obj :g :group) (obj :h :group) (obj :a :text {:x 0 :y 0 :width 5 :height 5})])]
    (is (= [:a] (map :item-id (build/nest objects [:g :a :h] {}))))
    (is (= [:g :a] (map :item-id (build/nest objects [:g :a] {:a :g}))))
    (is (= [:h :g :a] (map :item-id (build/nest objects [:h :g :a] {:a :g :g :h}))))))

(deftest an-object-is-placed-in-whole-units-a-shape-at-its-ideal-size
  (let [rect {:x 10.4 :y 20.6 :width 240.000004 :height 120.5}
        placed (fn [type] (:data (build/placed {:data {:object-type type :autosize true :ideal-size {:width 1 :height 1}}} rect 90)))]
    (is (= {:rect {:x 10 :y 20 :width 241 :height 121} :ideal-size {:width 240.000004 :height 120.5} :angle 90}
           (select-keys (placed :text) [:rect :ideal-size :angle])))
    (is (nil? (:autosize (placed :text))))
    (is (= {:x 10 :y 20 :width 240.000004 :height 120.5} (:rect (placed :shape))))
    (is (= {:x 10 :y 20 :width 240.000004 :height 120.5} (:rect (placed :simple-note))))))

(deftest looks-are-applied-to-an-object
  (let [o {:data {:style {:color :white :deco :fill}}}]
    (is (= {:color :blue :deco :outline :no-fill? true} (:style (:data (build/with-look o {:color :blue :deco :outline :no-fill? true})))))
    (is (= {:color :white :deco :outline :no-fill? true} (:style (:data (build/with-look o {:color nil :deco :fill :no-fill? true})))))
    (is (= {:color :red :deco :fill} (:style (:data (build/with-look (assoc-in o [:data :style :no-fill?] true) {:color :red :deco :fill :no-fill? false})))))))
