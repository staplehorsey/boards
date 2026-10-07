(ns template.browser.model-test
  (:require [cljs.test :refer [deftest is testing]]
            [template.browser.model :as model]))

(defn- template [id title created & {:as data}]
  {:item-id id :item-type :file :created (js/Date. created) :data (merge {:title title :file-type :board} data)})

(def ^:private ts
  [(template :a "Retro" 1000 :description "Look back on a sprint")
   (template :b "Plan" 3000 :tags [:project-management])
   (template :c "Brainstorm" 2000)
   (template :d "Roadmap" 4000 :tags [:project-management :popular])])

(deftest suggestions-take-the-recent-then-the-newest-then-some-more
  (let [ids #(mapv :item-id %)
        no-shuffle identity]
    (is (= [:c :d :b :a] (ids (model/suggestions ts [:c] no-shuffle))) "recent first, then the three newest, then the rest")
    (is (= [:a :b :c :d] (ids (model/suggestions ts [:a :b :c :d] no-shuffle))) "none twice")
    (is (= 15 (count (model/suggestions (map #(template % (str %) %) (range 40)) (range 10) no-shuffle)))
        "six used last, three newest and six more")))

(deftest a-search-ranks-names-over-descriptions
  (is (= [:b] (mapv :item-id (model/search ts "plan"))))
  (is (= [:a] (mapv :item-id (model/search ts "sprint"))) "the description counts")
  (is (= [] (model/search ts "zzz")))
  (testing "every word has to match"
    (is (= [:a] (mapv :item-id (model/search ts "retro sprint"))))
    (is (= [] (model/search ts "retro plan")))))

(deftest results-by-query
  (let [ids #(mapv :item-id %)
        results #(model/results % ts [] identity)]
    (is (= [:c :b :a :d] (ids (results {:type :workspace}))) "alphabetical")
    (is (= [:b :d] (ids (results {:type :project-management}))))
    (is (= [:d] (ids (results {:type :popular}))))
    (is (= [] (results {:type :diagrams})))
    (is (= [:b] (ids (results {:type :search :query "Plan"}))))))

(deftest what-a-query-is-called
  (is (= "Suggested templates" (model/heading {:type :suggested} "My boards")))
  (is (= "My boards" (model/heading {:type :workspace} "My boards")))
  (is (= "Results for “plan”" (model/heading {:type :search :query "plan"} "My boards")))
  (is (= "Project management templates" (model/heading {:type :project-management} "My boards")))
  (is (true? (model/searching? {:type :search :query "x"})))
  (is (false? (model/searching? {:type :search :query " "}))))

(deftest the-built-in-set-joins-the-suggestions-and-the-categories
  (let [own [{:item-id :own :data {:tags []}}]
        builtin (map (fn [i] {:item-id (keyword (str "b" i)) :data {:tags (if (even? i) [:retrospective] [:planning])}}) (range 12))
        ids #(mapv :item-id %)]
    (is (= [:own] (ids (model/results {:type :workspace} own [] identity builtin))) "My boards are the user's own")
    (is (= 13 (count (model/results {:type :all} own [] identity builtin))))
    (is (= 6 (count (model/results {:type :retrospective} own [] identity builtin))) "by the categories they are in")
    (let [s (model/results {:type :suggested} own [] identity builtin)]
      (is (= :own (first (ids s))) "the newest of the user's first")
      (is (= 9 (count s)) "then eight of the built-in set"))
    (is (= [] (model/results {:type :all} [] [] identity [])) "none when hidden")))
