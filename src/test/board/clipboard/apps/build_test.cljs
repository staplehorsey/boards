(ns board.clipboard.apps.build-test
  (:require [board.clipboard.apps.build :as build]
            [cljs.test :refer [deftest is]]))

(defn- blocks [content]
  (mapv (fn [b] [(:tag b) (:indent b) (:content b)]) (sort-by :idx (vals content))))

(deftest text-of-lines-is-a-block-a-line
  (is (= [[:p nil ["one"]] [:p nil []] [:p nil ["two"]]]
         (blocks (build/lines-content "one\n\ntwo")))))

(deftest a-list-after-text-lies-one-level-in
  (let [list-after-text #'build/indent-lists-after-text]
    (is (= [[:p nil] [:ul 1] [:ul 2] [:ol 1] [:p nil]]
           (mapv (juxt :tag :indent)
                 (list-after-text [{:tag :p} {:tag :ul :indent 0} {:tag :ul :indent 1} {:tag :ol :indent 0} {:tag :p}]))))
    ;; A list the text starts with stays, and one after the first list's text is one in again.
    (is (= [[:ul nil] [:p nil] [:ul 1]]
           (mapv (juxt :tag :indent)
                 (list-after-text [{:tag :ul} {:tag :p} {:tag :ul}]))))))

(deftest text-size-is-the-nearest-the-object-has
  (is (= :l1 (build/font-size-key {:data {:object-type :text}} 24)))
  (is (= :l3 (build/font-size-key {:data {:object-type :text}} 64)))
  (is (= :l2 (build/font-size-key {:data {:object-type :simple-note}} 64)))
  (is (nil? (build/font-size-key {:data {:object-type :text}} 0)))
  (is (nil? (build/font-size-key {:data {:object-type :text}} nil))))

(deftest points-rect-encloses-the-points
  (is (= {:x 1 :y 2 :width 9 :height 8} (build/points-rect [{:x 1 :y 2} {:x 10 :y 10} {:x 5 :y 4}])))
  (is (nil? (build/points-rect []))))
