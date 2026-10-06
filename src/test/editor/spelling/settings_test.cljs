(ns editor.spelling.settings-test
  (:require [cljs.test :refer [deftest is]]
            [editor.spelling.state :as spelling]
            [uni.flow :as flow]))

(deftest check-spelling-can-be-turned-off
  (is (true? (spelling/check-spelling?)))
  (let [db (spelling/set-check-spelling {} false)]
    (is (false? (spelling/check-spelling?)))
    (is (false? (flow/sub db ::spelling/check-spelling?))))
  (let [db (spelling/set-check-spelling {} true)]
    (is (true? (spelling/check-spelling?)))
    (is (true? (flow/sub db ::spelling/check-spelling?)))))
