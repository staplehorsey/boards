(ns board.history.state-test
  (:require [board.history.state :as h]
            [cljs.test :refer [deftest is testing]]))

(defn- change [ktag time user id]
  {:ktag ktag :time time :user-id user :item {:item-id id :item-type :object :data {:v ktag}}})

(deftest segments-group-runs-by-one-person
  (let [entries [(change 1 0 :a :x) (change 2 30000 :a :x) (change 3 200000 :a :x) (change 4 210000 :b :y)]]
    (is (= [[1 2] [3] [4]] (map :ktags (h/timeline-segments entries))))))

(deftest snapshot-at-a-change
  (let [entries [(change 1 0 :a :x) (change 3 1 :a :x) (change 2 2 :a :y)]
        current {:x {:item-id :x :data {:v :now}} :z {:item-id :z}}]
    (testing "each touched object is as of the latest change at or before"
      (is (= 1 (get-in (h/snapshot current entries 2 false) [:x :data :v])))
      (is (= 3 (get-in (h/snapshot current entries 3 false) [:x :data :v]))))
    (testing "an object whose first change is later did not exist yet"
      (is (not (contains? (h/snapshot current entries 1 false) :y))))
    (testing "unless older changes are still to load: the earliest known stands in"
      (is (contains? (h/snapshot current entries 1 true) :y)))
    (testing "untouched objects are as now"
      (is (contains? (h/snapshot current entries 1 false) :z)))))

(deftest log-pages-and-selection
  (let [db (-> {::h/sessions {:p {:file-id 1 :entries [] :selected nil :older? true :loading? true}}}
               (h/log-page-loaded :p [(change 3 3 :a :x) (change 2 2 :a :x)]))]
    (is (= [2 3] (map :ktag (get-in db [::h/sessions :p :entries]))))
    (is (= 3 (get-in db [::h/sessions :p :selected])) "the newest change is selected")
    (is (false? (get-in db [::h/sessions :p :older?])) "a short page is the log's start")
    (is (= 2 (get-in (h/select-prev-change db :p) [::h/sessions :p :selected])))
    (is (= 3 (get-in (h/select-next-change db :p) [::h/sessions :p :selected])))
    (is (= 2 (get-in (h/select-first-change db :p) [::h/sessions :p :selected])))
    (is (not (contains? (::h/sessions (h/exit-history-mode db :p)) :p)))))
