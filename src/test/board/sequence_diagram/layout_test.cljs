(ns board.sequence-diagram.layout-test
  (:require [board.sequence-diagram.diagram :as d]
            [board.sequence-diagram.layout :as layout]
            [cljs.test :refer [deftest is testing]]))

(def box {:width 192 :height 46})

(defn- diagram-with [& events]
  (reduce (fn [o [id from to]] (d/add-event o id from to (count (d/events o))))
          (-> {:data {:diagram {:participants {} :events {}}}}
              (d/add-participant :a 0) (d/add-participant :b 1) (d/add-participant :c 2))
          events))

(defn- sizes [& [events]]
  {:participants {:a box :b box :c box} :events (or events {}) :line-height 24})

(deftest participants-are-a-gap-apart
  (let [{:keys [participants]} (layout/lay-out (diagram-with) (sizes))]
    (is (= [0 256 512] (mapv #(get-in participants [% :rect :x]) [:a :b :c])) "192 wide and 64 apart")
    (is (every? #(= 0 (get-in participants [% :rect :y])) [:a :b :c]))))

(deftest a-label-pushes-participants-apart
  (let [o (diagram-with [:e :a :b])
        {:keys [participants]} (layout/lay-out o (sizes {:e {:width 400 :height 40}}))
        x #(get-in participants [% :rect :x])]
    (is (= 496 (- (x :b) (x :a))) "the centers are the label and 96 apart")
    (is (= (- (x :c) (x :b)) 256) "the others stay")))

(deftest events-go-down-in-order
  (let [o (diagram-with [:e1 :a :b] [:e2 :b :c])
        {:keys [events participants rect]} (layout/lay-out o (sizes))]
    (testing "without labels they are 48 apart, below the participants"
      (is (= 94 (get-in events [:e1 :dy])) "46 and 48")
      (is (= 142 (get-in events [:e2 :dy]))))
    (testing "every lifeline ends 12 below the last event"
      (is (= 202 (get-in participants [:a :stem-height])))
      (is (= 202 (get-in participants [:c :stem-height]))))
    (testing "an event's rect spans its ends"
      (is (= {:x 92 :y 74 :width 264 :height 40} (get-in events [:e1 :rect]))))
    (testing "the whole diagram"
      (is (= {:x 0 :y 0 :width 704 :height 202} rect)))))

(deftest a-label-takes-room
  (let [o (diagram-with [:e1 :a :b] [:e2 :b :c])
        {:keys [events participants]} (layout/lay-out o (sizes {:e1 {:width 100 :height 40}}))]
    (testing "its arrow is through the middle of it"
      (is (= 114 (get-in events [:e1 :dy])) "46 + 48 + 20"))
    (testing "the next is 48 below it"
      (is (= 182 (get-in events [:e2 :dy]))))
    (is (= 242 (get-in participants [:b :stem-height])))))

(deftest a-message-to-itself-loops
  (let [o (diagram-with [:e :b :b])
        {:keys [events participants]} (layout/lay-out o (sizes {:e {:width 80 :height 30}}))
        e (:e events)]
    (is (:loop? e))
    (is (= 94 (:dy e)) "it starts at the top")
    (is (= (+ 94 30 48) (:to-dy e)) "and comes back its height and 48 below")
    (is (= 352 (:x (:rect e))) "from the center")
    (is (= (+ 94 30 48 48) (- (get-in participants [:a :stem-height]) 12)))))

(deftest event-rects
  (testing "a flat event is a line's height, 4 past each end"
    (let [r (layout/event-rect {:x 0 :y 0 :width 192 :height 46} {:x 256 :y 0 :width 192 :height 46} false 100 nil 24)]
      (is (= {:x 92 :y 80 :width 264 :height 40} (:rect r)))
      (is (= 100 (:arrow-y r)))))
  (testing "a wide label widens it"
    (let [r (layout/event-rect {:x 0 :y 0 :width 192 :height 46} {:x 256 :y 0 :width 192 :height 46} false 100 {:width 400 :height 20} 24)]
      (is (= {:x 24 :y 80 :width 400 :height 40} (select-keys (:rect r) [:x :y :width :height])) "centered between them: 224 -/+ 200")
      (is (= 40 (:height (:rect r))))))
  (testing "a tall label sets its height"
    (is (= 60 (:height (:rect (layout/event-rect {:x 0 :y 0 :width 192 :height 46} {:x 256 :y 0 :width 192 :height 46}
                                                 false 100 {:width 50 :height 60} 24)))))))
