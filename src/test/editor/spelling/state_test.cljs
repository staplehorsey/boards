(ns editor.spelling.state-test
  (:require [cljs.test :refer [deftest is]]
            [editor.spelling.state :as spelling]))

(deftest parse-words-splits-on-space-comma-and-lines
  (is (= #{"foo" "bar" "baz" "qux"} (spelling/parse-words "foo, bar baz,\nqux  ")))
  (is (= #{} (spelling/parse-words nil)))
  (is (= #{} (spelling/parse-words " , "))))
