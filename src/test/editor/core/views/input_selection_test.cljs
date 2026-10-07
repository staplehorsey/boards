(ns editor.core.views.input-selection-test
  (:require [cljs.test :refer [deftest is]]
            [editor.core.views.input :as input]))

(deftest the-selection-is-kept-as-positions
  (let [db (input/set-selection {} :doc [:a 1] [:a 4])]
    (is (= {:object-id :doc :anchor [:a 1] :focus [:a 4]} (input/selection db)))
    (is (identical? db (input/set-selection db :doc [:a 1] [:a 4])))
    (is (nil? (input/selection (input/clear-selection db :doc))))
    (is (some? (input/selection (input/clear-selection db :other))))))

(deftest a-selection-waits-per-editor
  (let [db (-> {} (input/set-pending :a [:x 2]) (input/set-pending :b {:anchor [:y 0] :focus [:y 3]}))]
    (is (= [:x 2] (input/pending db :a)))
    (is (= {:anchor [:y 0] :focus [:y 3]} (input/pending db :b)))
    (is (nil? (input/pending (input/set-pending db :a nil) :a)))
    (is (= [:x 2] (input/pending (input/set-pending db :b nil) :a)))
    (is (identical? db (input/set-pending db :a [:x 2])))))
