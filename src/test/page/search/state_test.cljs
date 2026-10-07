(ns page.search.state-test
  (:require [cljs.test :refer [deftest is]]
            [page.search.state :as s]))

(def ^:private t #uuid "00000000-0000-4000-8000-000000000001")
(def ^:private a #uuid "00000000-0000-4000-8000-0000000000a1")
(def ^:private tog #uuid "00000000-0000-4000-8000-0000000000a2")
(def ^:private child #uuid "00000000-0000-4000-8000-0000000000a3")

(def doc
  {:data {:content {t {:tag :title :idx "1" :content ["Beta plan"]}
                    a {:tag :p :idx "2" :content ["a Beta and another BETA"]}
                    tog {:tag :togglelist :idx "3" :indent 0 :collapsed? true :content ["Section"]}
                    child {:tag :p :idx "4" :indent 1 :content ["inner beta"]}}}})

(deftest the-matches-are-in-the-order-of-the-doc
  (is (= [[t 0 4] [a 2 6] [a 19 23] [child 6 10]]
         (mapv (juxt :block-id :start :end) (s/matches doc "beta"))))
  (is (= [] (s/matches doc "  ")))
  (is (= [] (s/matches doc "zzz"))))

(deftest a-match-in-a-collapsed-toggle-opens-it
  (let [db (s/reveal {:items {}} nil child)]
    (is (nil? (::s/expanded db)) "nothing is open without the doc"))
  (is (= [tog] (#'s/hidden-in (sort-by (comp str :idx val) (get-in doc [:data :content])) #{} child)))
  (is (empty? (#'s/hidden-in (sort-by (comp str :idx val) (get-in doc [:data :content])) #{tog} child)) "already open")
  (is (empty? (#'s/hidden-in (sort-by (comp str :idx val) (get-in doc [:data :content])) #{} a)) "a block outside it"))
