(ns common.table.reorder-state-test
  (:require [cljs.test :refer [deftest is]]
            [board.table.model :as reorder]))

(def table
  {:data {:rect {:x 100 :y 50}
          :cols {:a {:x 1 :width 98} :b {:x 101 :width 98} :c {:x 201 :width 98}}
          :rows {:r1 {:y 1 :height 38} :r2 {:y 41 :height 38}}}})

(deftest drop-target-counts-the-others-before-the-pointer
  (is (= 0 (reorder/drop-target table {:kind :cols :ids [:a]} {:x 120 :y 0})))
  (is (= 1 (reorder/drop-target table {:kind :cols :ids [:a]} {:x 260 :y 0})))
  (is (= 2 (reorder/drop-target table {:kind :cols :ids [:a]} {:x 600 :y 0})))
  (is (= 1 (reorder/drop-target table {:kind :rows :ids [:r1]} {:x 0 :y 600}))))
