(ns editor.selection.move-test
  (:require [cljs.test :refer [deftest is]]
            [editor.selection.move :as move]))

(def b1 #uuid "00000000-0000-4000-8000-000000000001")
(def b2 #uuid "00000000-0000-4000-8000-000000000002")
(def b3 #uuid "00000000-0000-4000-8000-000000000003")

(def o {:data {:content {b1 {:idx "a" :content ["hello"]}
                         b2 {:idx "b" :content ["שלום"]}
                         b3 {:idx "c" :content ["hello שלום"]}}}})

(deftest orientation-of-a-block
  (is (= :ltr (move/orientation o b1)))
  (is (= :rtl (move/orientation o b2)))
  (is (= :mixed (move/orientation o b3))))

(deftest own-moves-in-one-direction-only
  (is (move/own-move? o :backward :character [b1 1] [b1 1]))
  (is (move/own-move? o :backward :character [b2 1] [b2 1]))
  (is (not (move/own-move? o :backward :character [b3 1] [b3 1])))
  (is (not (move/own-move? o :up :character [b1 1] [b1 1]))))
