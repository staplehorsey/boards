(ns uni.core.vindex-test
  (:require [cljs.test :refer [deftest is testing]]
            [uni.core.vindex :as vindex]))

(deftest free-key-orders-a-collision-by-id
  (let [a (uuid "00000000-0000-0000-0000-00000000000a")
        b (uuid "00000000-0000-0000-0000-00000000000b")
        c (uuid "00000000-0000-0000-0000-00000000000c")]
    (testing "a free key, or the item's own, is kept"
      (is (= [2] (vindex/free-key (vindex/empty-index) b [2])))
      (is (= [2] (vindex/free-key (vindex/assoc-id (vindex/empty-index) b [2]) b [2]))))
    (testing "the id that sorts later goes just after, the earlier just before"
      (let [index (-> (vindex/empty-index) (vindex/assoc-id c [1]) (vindex/assoc-id a [2]))
            after (vindex/free-key index b [2])]
        (is (pos? (vindex/compare-keys after [2])))
        (is (nil? (vindex/id-at index after))))
      (let [index (-> (vindex/empty-index) (vindex/assoc-id c [1]) (vindex/assoc-id b [2]))
            before (vindex/free-key index a [2])]
        (is (neg? (vindex/compare-keys before [2])))
        (is (pos? (vindex/compare-keys before [1])))))
    (testing "both sides of a collision end in the same order"
      ;; Here a then b arrive; there b then a: a below b either way.
      (let [here (let [i (vindex/assoc-id (vindex/empty-index) a [2])] (vindex/assoc-id i b (vindex/free-key i b [2])))
            there (let [i (vindex/assoc-id (vindex/empty-index) b [2])] (vindex/assoc-id i a (vindex/free-key i a [2])))]
        (is (= [a b] (vindex/ordered-ids here) (vindex/ordered-ids there)))))))
