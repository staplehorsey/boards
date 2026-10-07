(ns board.sidebar.templates.model-test
  (:require [board.sidebar.templates.model :as model]
            [cljs.test :refer [deftest is testing]]))

(defn- template [id created]
  {:item-id id :item-type :file :created (js/Date. created) :data {:template? true :file-type :board}})

(deftest suggestions-are-the-recent-then-the-newest
  (let [suggested model/suggestions
        ts [(template :a 1000) (template :b 3000) (template :c 2000) (template :d 4000) (template :e 5000)]]
    (testing "no recent: the newest three"
      (is (= [:e :d :b] (mapv :item-id (suggested ts [])))))
    (testing "the recent ones first, in the order of use, then the newest the rest"
      (is (= [:a :c :e :d :b] (mapv :item-id (suggested ts [:a :c])))))
    (testing "a recent template that is gone is skipped, and none is listed twice"
      (is (= [:e :d :b :c] (mapv :item-id (suggested ts [:gone :e])))))
    (testing "each group tells where its templates came from"
      (is (= [:recently-used :new-boards :new-boards :new-boards] (mapv :track-group (suggested ts [:a])))))
    (testing "three from each group at most"
      (is (= 6 (count (suggested (map #(template % %) (range 20)) (range 5))))))))

(deftest the-tip-needs-the-first-close-and-a-tall-window
  (is (true? (model/show-tourtip? true (model/tall-enough? 1000))))
  (is (false? (model/show-tourtip? true (model/tall-enough? 600))))
  (is (false? (model/show-tourtip? nil (model/tall-enough? 1000))))
  (is (false? (model/tall-enough? nil))))
