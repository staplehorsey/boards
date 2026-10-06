(ns editor.smart-delimiters.model-test
  (:require [cljs.test :refer [deftest is]]
            [editor.core.model.nodes :as nodes]
            [editor.smart-delimiters.model :as model]))

(deftest code-turns-curly-quotes-straight
  (is (= "say \"hi\" it's" (nodes/text (model/straighten ["say “hi” it’s"] 0 nil))))
  (is (= "say “hi” x" (nodes/text (model/straighten ["say “hi” x"] 0 3))) "only the range")
  (is (= ["a " [:b "\"b\""]] (model/straighten ["a " [:b "“b”"]] 0 nil)) "marks stay"))

(deftest taking-code-off-turns-straight-quotes-curly
  (is (= "say “hi” it’s ‘a’" (nodes/text (model/curl ["say \"hi\" it's 'a'"] 0 nil))))
  (is (= "“x”" (nodes/text (model/curl ["\"x\""] 0 nil)))))
