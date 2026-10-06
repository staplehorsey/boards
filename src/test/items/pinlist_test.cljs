(ns items.pinlist-test
  (:require [cljs.test :refer [deftest is]]
            [items.state.pinlist :as pinlist]
            [uni.flow :as flow]))

(deftest favorites-are-kept-per-workspace-in-order
  (let [db (-> {:active-workspace-id "w"}
               (pinlist/set-favorites "w" [:a :b :c])
               (pinlist/set-favorites "x" [:z]))]
    (is (= [:a :b :c] (flow/sub db :items.state.pinlist/ordered-item-ids)))
    (is (true? (flow/sub db :items.state.pinlist/item-in-favorites? :b)))
    (is (false? (flow/sub db :items.state.pinlist/item-in-favorites? :z)))
    (is (= [:z] (flow/sub (assoc db :active-workspace-id "x") :items.state.pinlist/ordered-item-ids)))
    (is (= [] (flow/sub (assoc db :active-workspace-id "y") :items.state.pinlist/ordered-item-ids)))))

(deftest the-local-library-has-no-favorites
  ;; Without a server the events leave the db alone and nothing is offered.
  (let [db {:active-workspace-id "w"}]
    (is (= db (pinlist/add-favorite db :a)))
    (is (= db (pinlist/remove-favorite db :a)))
    (is (= db (pinlist/reorder-item db :a nil)))
    (is (false? (flow/sub db :items.state.pinlist/available?)))))
