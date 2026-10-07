(ns board.sequence-diagram.drag-test
  (:require [board.sequence-diagram.diagram :as d]
            [board.sequence-diagram.drag :as drag]
            [cljs.test :refer [deftest is testing]]))

;; Three participants 192 wide, 256 apart (centers 96, 352, 608), and events
;; between them 48px apart below the first participant's top.
(defn- diagram-of []
  (-> {:data {:diagram {:participants {} :events {}}}}
      (d/add-participant :a 0)
      (d/add-participant :b 1)
      (d/add-participant :c 2)
      (d/add-event :one :a :b 0)
      (d/add-event :two :a :b 1)
      (d/add-event :loop :c :c 2)))

(def ^:private positions
  {:a {:rect {:x 0 :y 0 :width 192 :height 46}}
   :b {:rect {:x 256 :y 0 :width 192 :height 46}}
   :c {:rect {:x 512 :y 0 :width 192 :height 46}}
   :one {:rect {:x 92 :y 100 :width 264 :height 40} :dy 120}
   :two {:rect {:x 92 :y 150 :width 264 :height 40} :dy 170}
   :loop {:rect {:x 608 :y 200 :width 100 :height 70} :dy 220}})

(deftest a-value-goes-to-the-nearest-place-by-the-midpoints
  (is (= 0 (drag/nearest-index -50 [96 352 608])))
  (is (= 0 (drag/nearest-index 200 [96 352 608])) "short of the midpoint 224")
  (is (= 1 (drag/nearest-index 230 [96 352 608])))
  (is (= 1 (drag/nearest-index 470 [96 352 608])))
  (is (= 2 (drag/nearest-index 490 [96 352 608])))
  (is (= 2 (drag/nearest-index 5000 [96 352 608])) "the last")
  (is (= 0 (drag/nearest-index 40 [96])) "one place"))

(deftest participants-and-events-are-placed-by-where-they-are-dragged
  (let [o (diagram-of)
        ps (d/participants o)
        es (d/events o)]
    (is (= 2 (drag/participant-index 600 ps positions)))
    (is (= 0 (drag/participant-index 10 ps positions)))
    (is (= 0 (drag/event-index 100 es positions)) "above the first")
    (is (= 1 (drag/event-index 160 es positions)))
    (is (= 2 (drag/event-index 400 es positions)) "below the last")))

(deftest an-event-dragged-sideways-keeps-how-many-participants-it-spans
  (let [o (diagram-of)
        ps (d/participants o)
        one (d/event o :one)]
    (is (= {:from :a :to :b} (drag/event-ends 100 ps positions one)) "where it is")
    (is (= {:from :b :to :c} (drag/event-ends 600 ps positions one)) "one participant right")
    (testing "a message to oneself stays one"
      (is (= {:from :a :to :a} (drag/event-ends 0 ps positions (d/event o :loop)))))
    (testing "a flipped event keeps its direction"
      (is (= {:from :c :to :b} (drag/event-ends 600 ps positions (assoc one :from :b :to :a)))))
    (is (nil? (drag/event-ends 0 ps positions (assoc one :from :gone))))))

(deftest the-ends-of-events-are-found-within-15px
  (let [o (diagram-of)
        es (d/events o)
        one (d/event o :one)]
    (is (= {:x 96 :y 120} (drag/end-point positions one :from)) "at the first participant's middle, at the event's height")
    (is (= {:x 352 :y 120} (drag/end-point positions one :to)))
    (testing "a message to oneself leaves and comes back below"
      (is (= {:x 608 :y 220} (drag/end-point positions (d/event o :loop) :from)))
      (is (= {:x 608 :y 290} (drag/end-point positions (d/event o :loop) :to))))
    (is (= :from (drag/end-at positions one {:x 100 :y 125})))
    (is (= :to (drag/end-at positions one {:x 345 :y 112})))
    (is (nil? (drag/end-at positions one {:x 200 :y 120})) "mid way")
    (is (= {:event-id :two :which :to} (drag/event-at-end positions es {:x 352 :y 170})))
    (is (nil? (drag/event-at-end positions es {:x 0 :y 0})))
    (testing "the nearest participant to a point"
      (is (= :b (drag/nearest-participant 300 (d/participants o) positions)))
      (is (= :c (drag/nearest-participant 9999 (d/participants o) positions))))))

(deftest a-dragged-part-is-drawn-within-the-row
  (is (= 96 (drag/participant-center -400 [96 352 608])) "no further left than the first")
  (is (= 250 (drag/participant-center 250 [96 352 608])))
  (is (= 608 (drag/participant-center 900 [96 352 608])))
  (is (= 190 (drag/event-dy 150 40 120 400)) "moved as the pointer has")
  (is (= 120 (drag/event-dy 150 -100 120 400)) "no higher than the first event")
  (is (= 400 (drag/event-dy 150 900 120 400)) "no lower than the lifelines allow"))

(deftest a-drop-changes-the-diagram
  (let [o (diagram-of)
        ids #(mapv :identifier %)]
    (is (= [:b :c :a] (ids (d/participants (drag/after-drag o {:type :participant :id :a :index 2})))))
    (is (= [:two :loop :one] (ids (d/events (drag/after-drag o {:type :event :id :one :index 2})))))
    (let [moved (drag/after-drag o {:type :event :id :two :index 1 :ends {:from :b :to :c}})]
      (is (= [:b :c] ((juxt :from :to) (d/event moved :two)))))
    (testing "an end moved to another participant"
      (let [moved (drag/after-drag o {:type :end :id :one :which :to :ends {:from :a :to :c}})]
        (is (= [:a :c] ((juxt :from :to) (d/event moved :one))))
        (is (= (ids (d/events o)) (ids (d/events moved))) "the order is kept")))
    (is (= o (drag/after-drag o {:type :participant :id :a})) "no place, no change")))
