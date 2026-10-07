(ns editor.toggle.state-test
  (:require [cljs.test :refer [deftest is]]
            [editor.toggle.state :as s]))

;; A, A1, A1a, A2 | B, B1 | plain text | C
(def blocks
  (mapv (fn [[k v]] (first {k v}))
  [[:t {:tag :title}]
   [:a {:tag :togglelist :indent 0}]
   [:a1 {:tag :togglelist :indent 1}]
   [:a1a {:tag :togglelist :indent 2}]
   [:a2 {:tag :togglelist :indent 1}]
   [:b {:tag :togglelist :indent 0}]
   [:b1 {:tag :togglelist :indent 1}]
   [:p {:tag :p :indent 0}]
   [:c {:tag :togglelist :indent 0}]]))

(deftest a-click-sets-the-toggle-alone
  (is (= [:a] (s/toggled-ids blocks :a false false))))

(deftest alt-sets-the-toggles-beside-it
  (is (= [:a :b :c] (s/toggled-ids blocks :b true false)))
  (is (= [:a1 :a2] (s/toggled-ids blocks :a2 true false)) "only under the same parent"))

(deftest shift-sets-the-toggles-inside-it
  (is (= [:a :a1 :a1a :a2] (s/toggled-ids blocks :a false true)))
  (is (= [:b :b1] (s/toggled-ids blocks :b false true))))

(deftest both-set-the-ones-inside-those-beside-it
  (is (= [:a :a1 :a1a :a2 :b :b1 :c] (s/toggled-ids blocks :c true true))))
