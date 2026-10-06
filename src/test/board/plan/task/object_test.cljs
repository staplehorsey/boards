(ns board.plan.task.object-test
  (:require [board.plan.task.object :as state]
            [cljs.test :refer [deftest is testing]]))

(deftest edit-nodes-keeps-untouched-keys
  (let [nodes (state/title-nodes "hello")
        ks (vec (keys nodes))]
    (testing "an insertion in the middle"
      (let [n (state/edit-nodes nodes "hello" "helXlo")]
        (is (= "helXlo" (apply str (vals n))))
        (is (every? (set (keys n)) ks))))
    (testing "a deletion keeps the others' keys"
      (let [n (state/edit-nodes nodes "hello" "hllo")]
        (is (= "hllo" (apply str (vals n))))
        (is (= [(ks 0) (ks 2) (ks 3) (ks 4)] (vec (keys n))))))
    (testing "nodes that do not spell the title are made afresh"
      (is (= "ab" (apply str (vals (state/edit-nodes nil "x" "ab"))))))
    (testing "everything deleted"
      (is (nil? (state/edit-nodes nodes "hello" ""))))))
