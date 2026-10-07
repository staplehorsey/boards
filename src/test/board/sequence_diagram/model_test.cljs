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

;; Original: N7e, L7e, P7e and Q7e (the quick-add pill's reading of the board).
(defn- actor-at [id x & [data]]
  {:item-id id :parent-id :board :item-type :object
   :data (merge {:object-type :sd-actor :style {:color :whimsy-blue :deco :outline}
                 :rect {:x x :y 50 :width 192 :height 46} :stem-height 384}
                data)})

(defn- board [& os] (into {} (map (juxt :item-id identity)) os))

(deftest the-nearest-actor-at-a-height-is-found-to-either-side
  (let [a (actor-at :a 0) b (actor-at :b 300) c (actor-at :c 600)
        short (actor-at :s 450 {:stem-height 100})
        children (board a b c short)]
    (testing "a height is on a lifeline clear of its ends"
      (is (m/on-lifeline? 200 a))
      (is (not (m/on-lifeline? 100 a)) "just under the box")
      (is (not (m/on-lifeline? 430 a)) "near the end"))
    (testing "the nearest to the right, and to the left"
      (is (= :b (:item-id (m/nearest-actor children a :right 200))))
      (is (= :a (:item-id (m/nearest-actor children b :left 200)))))
    (testing "an actor whose lifeline is too short at that height is passed over"
      (is (= :c (:item-id (m/nearest-actor children b :right 200)))))
    (testing "none further than 800px, or on the wrong side"
      (is (nil? (m/nearest-actor (board a (actor-at :far 1500)) a :right 200)))
      (is (nil? (m/nearest-actor children a :left 200))))))

(deftest a-new-connector-takes-the-style-of-the-first-above-it
  (let [a (actor-at :a 0) b (actor-at :b 300)
        c (fn [id dy style] {:item-id id :item-type :object
                             :data {:object-type :connector :from-id :a :to-id :b :style style
                                    :from-rel {:dy dy} :to-rel {:dy dy}}})
        children (board a b (c :one 100 {:color :red}) (c :two 200 {:color :blue}))]
    (is (= :one (:item-id (m/nearest-connector children a 180))) "the first at or above it")
    (is (= :one (:item-id (m/nearest-connector children a 400))) "(the first, whatever is between)")
    (is (= :two (:item-id (m/nearest-connector children a 60))) "the last when all are below it")
    (is (nil? (m/nearest-connector (board a b) a 200)))))

(deftest actors-joined-by-connectors-are-found-through-them
  (let [ids [:a :b :c :d]
        [a b c d] (map-indexed (fn [i id] (actor-at id (* i 300))) ids)
        link (fn [id from to] {:item-id id :data {:object-type :connector :from-id from :to-id to}})
        children (board a b c d (link :ab :a :b) (link :bc :c :b))]
    (is (= #{:a :b :c} (set (map :item-id (m/connected children :a)))) "through b to c")
    (is (= #{:d} (set (map :item-id (m/connected children :d)))) "d joins none")))

(deftest an-actor-added-beside-sits-96px-away-in-the-same-row
  (let [a (actor-at :a 100)
        {:keys [x y width height]} (m/rect-of a)]
    (is (= {:x (+ x width 96) :y y :width width :height height} (m/beside-rect a :right)))
    (is (= {:x (- x 96 width) :y y :width width :height height} (m/beside-rect a :left)))))
