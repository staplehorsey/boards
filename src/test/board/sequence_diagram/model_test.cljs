(ns board.sequence-diagram.model-test
  (:require [board.sequence-diagram.model :as m]
            [cljs.test :refer [deftest is testing]]))

(defn- actor
  ([] (actor {}))
  ([data]
   {:item-id :a :parent-id :board :item-type :object
    :data (merge {:object-type :sd-actor :style {:color :whimsy-blue :deco :outline}
                  :rect {:x 100 :y 50 :width 192 :height 46} :stem-height 384}
                 data)}))

(defn- connector [from-id from-dy to-id to-dy]
  {:item-id (random-uuid)
   :data {:object-type :connector :from-id from-id :to-id to-id
          :from-rel (cond-> {:rx 0.5} from-dy (assoc :dy from-dy :locked? true))
          :to-rel (cond-> {:rx 0.5} to-dy (assoc :dy to-dy :locked? true))}})

(deftest the-lifeline-hangs-from-the-box
  (let [a (actor)]
    (testing "the stem is 4 wide down the center, from the box's bottom to the stem height"
      (is (= {:x 194 :y 96 :width 4 :height 338} (m/stem-rect a 0))))
    (testing "the part the pointer hits is 36 wide"
      (is (= {:x 178 :y 96 :width 36 :height 338} (m/hit-rect a))))
    (testing "its end is below the box's top by the stem height"
      (is (= {:x 196 :y 434} (m/stem-end a))))
    (testing "the full rect is the box with the lifeline's height"
      (is (= {:x 100 :y 50 :width 192 :height 384} (m/full-rect a))))))

(deftest hits-the-box-and-the-lifeline
  (let [a (actor)]
    (is (m/hit? a {:x 150 :y 70}) "on the box")
    (is (m/hit? a {:x 205 :y 300}) "near the lifeline")
    (is (not (m/hit? a {:x 240 :y 300})) "beside the lifeline")
    (is (not (m/hit? a {:x 196 :y 500})) "below its end")))

(deftest the-lifeline-clears-its-connectors
  (let [a (actor)]
    (is (= 76 (m/min-stem-height a nil)) "30 below the box")
    (is (= 76 (m/min-stem-height a [20])))
    (is (= 312 (m/min-stem-height a [300])) "12 below the lowest connector")))

(deftest connectors-meet-the-lifeline-at-their-heights
  (let [items {:c1 (connector :a 100 :b 100)
               :c2 (connector :b 140 :a 140)
               :c3 (connector :a nil :b 10)
               :c4 (assoc (connector :a 200 :b 200) :deleted true)}]
    (is (= [100 140] (sort (m/connection-dys items :a))))
    (is (= [10 100 140] (sort (m/connection-dys items :b))))
    (is (= [100] (m/connector-dy (connector :a 100 :b 100) :a)))
    (is (= [100 100] (m/connector-dy (connector :a 100 :a 100) :a)) "a message to itself meets it twice")))

(deftest activation-boxes-join-when-close
  (let [boxes (fn [dys] (m/activation-boxes dys 46 384))]
    (testing "a 24px box about each height"
      (is (= [{:x -3 :y 88 :width 6 :height 24}] (boxes [100]))))
    (testing "boxes within 4 of each other are one"
      (is (= [{:x -3 :y 88 :width 6 :height 36}] (boxes [100 112])))
      (is (= [{:x -3 :y 88 :width 6 :height 24} {:x -3 :y 148 :width 6 :height 24}] (boxes [100 160]))))
    (testing "heights too near the box or past the end have none"
      (is (empty? (boxes [20])))
      (is (empty? (boxes [400]))))
    (testing "heights repeated are drawn once"
      (is (= 1 (count (boxes [100 100])))))))

(deftest text-sizes
  (is (= 16 (m/font-px (actor))))
  (is (= 26 (m/font-px (actor {:style {:font-size :l1}}))))
  (is (= 56 (m/min-width (actor)))))

;; Original: u7e, v7e and C7e.
(deftest an-icon-takes-room-beside-the-name
  (let [plain (actor)
        with-icon (actor {:icon-name "user"})
        big (actor {:icon-name "user" :style {:font-size :l1}})
        multicolor (actor {:icon-name "user" :style {:icon-deco :multicolor}})]
    (is (= 0 (m/icon-room plain)))
    (is (= 28 (m/icon-room with-icon)) "16px icon and a 12px space at the medium size")
    (is (= 42 (m/icon-room big)) "26 and 16 at the larger size")
    (is (= 32 (m/icon-room multicolor)) "a multicolor icon is four larger")
    (is (= {:left 16 :top 13 :right 16 :bottom 13} (m/text-padding plain)))
    (is (= {:left 44 :top 13 :right 16 :bottom 13} (m/text-padding with-icon)) "the name moves over for the icon")
    (is (= (+ 24 32) (m/min-width plain)))
    (is (= (+ 24 60) (m/min-width with-icon)))))
