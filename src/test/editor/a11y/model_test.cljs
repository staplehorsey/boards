(ns editor.a11y.model-test
  (:require [cljs.test :refer [deftest is]]
            [editor.a11y.model :as model]))

(def ^:private blocks
  [{:tag :h1 :content ["Plan"]}
   {:tag :ol :content ["one"]}
   {:tag :ol :content ["two"]}
   {:tag :ol :indent 1 :content ["inner"]}
   {:tag :ol :content ["three"]}
   {:tag :checklist :content ["done"] :checked? true}
   {:tag :divider}
   {:tag :p :content ["plain"]}])

(deftest blocks-are-told-as-the-original-says-them
  (is (= "Heading 1, Plan" (model/describe blocks 0)))
  (is (= "1. one" (model/describe blocks 1)))
  (is (= "2. two" (model/describe blocks 2)))
  (is (= "1. inner" (model/describe blocks 3)))
  (is (= "3. three" (model/describe blocks 4)))
  (is (= "Checked Item, done" (model/describe blocks 5)))
  (is (= "Divider" (model/describe blocks 6)))
  (is (= "plain" (model/describe blocks 7))))
