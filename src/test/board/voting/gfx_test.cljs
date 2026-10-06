(ns board.voting.gfx-test
  (:require [board.voting.gfx :as gfx]
            [cljs.test :refer [deftest is]]))

(defn- obj [type rect & [style]]
  {:item-type :object :data (cond-> {:object-type type :rect rect} style (assoc :style style))})

(deftest the-bubble-sits-in-the-bottom-right-corner
  ;; a plain object: 10 kept at the right and the bottom, a 40 by 40 box, so its center is 30 in each way
  (is (= {:cx 270 :cy 170 :r 20}
         (gfx/bubble-circle (obj :shape {:x 0 :y 0 :width 300 :height 200})))))

(deftest a-notes-padding-follows-its-text-size
  (let [rect {:x 100 :y 50 :width 200 :height 100}]
    (is (= {:cx 276 :cy 126 :r 20} (gfx/bubble-circle (obj :simple-note rect {:font-size :xs}))))
    (is (= {:cx 270 :cy 123 :r 20} (gfx/bubble-circle (obj :simple-note rect {:font-size :m}))))
    (is (= {:cx 270 :cy 120 :r 20} (gfx/bubble-circle (obj :task rect {:font-size :l0}))))
    ;; the bigger sizes keep nothing
    (is (= {:cx 280 :cy 130 :r 20} (gfx/bubble-circle (obj :simple-note rect {:font-size :l1}))))))
