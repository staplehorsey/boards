(ns items.sync.diff-test
  (:require [cljs.test :refer [deftest is]]
            [items.sync.diff :as diff]))

(deftest a-diff-has-what-changed-inside
  (is (nil? (diff/diff {:a 1} {:a 1})))
  (is (= {:ow {:b 2} :pw [:c]} (diff/diff {:a 1 :c 3} {:a 1 :b 2})))
  (is (= {:nw {:nodes {:ow {"13/a/" "i"} :pw ["12/a/"]}}}
         (diff/diff {:nodes {"12/a/" "H"}} {:nodes {"13/a/" "i"}}))))

(deftest a-diff-applies-to-what-it-was-made-from
  (let [old {:tag :p :nodes (sorted-map "12/a/" "H" "13/a/" "i") :style {:color :red :size 1}}
        new {:tag :p :nodes (sorted-map "12/a/" "H" "14/a/" "!") :style {:color :blue :size 1}}]
    (is (= new (diff/apply-diff old (diff/diff old new))))))

(deftest a-sorted-map-stays-sorted
  (let [out (diff/apply-diff {:nodes (sorted-map "12/a/" "H")} {:nw {:nodes {:ow {"11/a/" "A"}}}})]
    (is (sorted? (:nodes out)))
    (is (= ["11/a/" "12/a/"] (keys (:nodes out))))))

(deftest changes-to-different-keys-both-apply
  (let [base {:nodes {"12/a/" "H"}}
        mine (assoc-in base [:nodes "11/b/"] "A")
        theirs (assoc-in base [:nodes "13/c/"] "B")]
    ;; Their version arrives while mine is pending.
    (is (= {:nodes {"11/b/" "A" "12/a/" "H" "13/c/" "B"}} (diff/merge-remote base mine theirs)))
    ;; And mine goes out as a diff of what it changed.
    (is (= {:nw {:nodes {:ow {"11/b/" "A"}}}} (diff/diff base mine)))))

(deftest a-same-key-conflict-keeps-what-was-changed-here
  (let [base {:color :red :x 1}
        mine (assoc base :color :green :x 2)
        theirs (assoc base :color :blue)]
    (is (= {:color :green :x 2} (diff/merge-remote base mine theirs)))))

(deftest our-own-earlier-write-coming-back-changes-nothing
  (let [base {:text "Hello fro"}
        sent (assoc base :text "Hello from")
        mine (assoc base :text "Hello from Alice")]
    ;; The server's version is what we sent earlier (and someone's other key).
    (is (= (assoc mine :other 1) (diff/merge-remote base mine (assoc sent :other 1))))
    ;; A key we deleted since stays deleted.
    (is (= {:nodes {"a" "x"}} (diff/merge-remote {:nodes {"a" "x" "b" "y"}} {:nodes {"a" "x"}} {:nodes {"a" "x" "b" "y"}})))))
