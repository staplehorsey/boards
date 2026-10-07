(ns editor.reorder.state-test
  (:require [cljs.test :refer [deftest is]]
            [editor.reorder.state :as s]))

(def ^:private content
  {:t {:tag :title :idx "1" :content []}
   :a {:tag :p :idx "2" :content []}
   :b {:tag :p :idx "3" :content []}
   :c {:tag :p :idx "4" :content []}
   :d {:tag :p :idx "5" :content []}})

(defn- order [c] (mapv key (sort-by (comp str :idx val) c)))

(deftest a-block-goes-after-or-before-the-target
  (is (= [:t :b :c :a :d] (order (s/reordered content [:a] :c true))))
  (is (= [:t :b :a :c :d] (order (s/reordered content [:a] :c false))))
  (is (= [:t :d :a :b :c] (order (s/reordered content [:d] :a false)))))

(deftest several-blocks-keep-their-order
  (is (= [:t :c :a :b :d] (order (s/reordered content [:a :b] :c true))))
  (is (nil? (s/reordered content [:b :a] :b true)) "nothing moves onto itself")
  (is (= [:t :c :a :b :d] (order (s/reordered content [:b :a] :c true))) "in the order they were"))

(deftest nothing-moves-when-nothing-changes
  (is (nil? (s/reordered content [:b] :a true)))
  (is (nil? (s/reordered content [:b] :b true)))
  (is (nil? (s/reordered content [:t] :c true)) "the title stays")
  (is (nil? (s/reordered content [] :c true))))

(deftest nothing-goes-before-the-title
  (is (= [:t :c :a :b :d] (order (s/reordered content [:c] :t false)))))
