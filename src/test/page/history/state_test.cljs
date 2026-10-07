(ns page.history.state-test
  (:require [board.text.layout :as layout]
            [cljs.test :refer [deftest is testing]]
            [page.history.state :as h]
            [page.model :as model]))

(defn- file [title]
  {:item-id :page :item-type :file :parent-id :sec
   :data (model/title-data {:file-type :page} title)})

(defn- block [id idx text]
  {:item-id id :item-type :block :parent-id :page
   :data (model/block->data nil {:tag :p :idx idx :content (if (seq text) [text] [])})})

(defn- doc [& blocks]
  {:item-id :page :item-type :file
   :data {:file-type :page
          :content (into {} (map-indexed (fn [i [id tag text]]
                                           [id {:tag tag :idx (str (inc i)) :content (if (seq text) [text] [])}]))
                         blocks)}})

(deftest changed-blocks-are-the-new-and-the-altered
  (let [before (doc [:a :title "T"] [:b :p "one"] [:c :p "two"])
        after (doc [:a :title "T"] [:b :p "one!"] [:c :p "two"] [:d :p "new"])]
    (is (= #{:b :d} (h/changed-block-ids before after)))
    (is (= #{:a :b :c :d} (h/changed-block-ids nil after)) "the first change made all of it")
    (is (= #{:c} (h/changed-block-ids (doc [:c :h1 "two"]) (doc [:c :p "two"]))) "a block's kind is a change")))

;; A doc's log: the changes of its file and of its blocks, each with the item
;; as it was saved and as it was before.
(def ^:private log
  [{:ktag 1 :type :created :item-id :page :item (file "T") :before nil}
   {:ktag 2 :type :created :item-id :b :item (block :b "12" "one") :before nil}
   {:ktag 3 :type :updated :item-id :b :item (block :b "12" "one!") :before (block :b "12" "one")}
   {:ktag 4 :type :created :item-id :c :item (block :c "13" "new") :before nil}
   {:ktag 5 :type :updated :item-id :page :item (file "Title") :before (file "T")}])

(def ^:private now-children
  {:b (block :b "12" "one!") :c (block :c "13" "new")})

(defn- texts [d]
  (->> (get-in d [:data :content]) (sort-by (comp str :idx val)) (map (comp layout/block-text val)) vec))

(deftest looking-back-undoes-the-later-changes
  (let [at (fn [ktag] (h/doc-at-rev (file "Title") now-children log ktag))]
    (is (= ["Title" "one!" "new"] (texts (at 5))) "the doc as it is")
    (is (= ["T" "one!" "new"] (texts (at 4))) "the title change undone")
    (is (= ["T" "one!"] (texts (at 3))) "a block that wasn't there is gone")
    (is (= ["T" "one"] (texts (at 2))) "a block as it was")
    (is (= ["T"] (texts (at 1))))))

(deftest replaying-applies-the-changes-from-the-first
  (let [at (fn [ktag] (h/doc-at-fwd (file "Title") log ktag))]
    (is (= ["Title" "one!" "new"] (texts (at 5))))
    (is (= ["T" "one"] (texts (at 2))))
    (is (= ["T"] (texts (at 1))))
    (testing "a deleted block is not in it"
      (let [log (conj log {:ktag 6 :type :deleted :item-id :c :item (assoc (block :c "13" "new") :deleted true) :before (block :c "13" "new")})]
        (is (= ["Title" "one!"] (texts (h/doc-at-fwd (file "Title") log 6))))))))

(deftest what-a-change-altered-is-marked
  (let [at (fn [ktag] (h/doc-at-rev (file "Title") now-children log ktag))]
    (is (= #{:b} (h/changed-block-ids (at 2) (at 3))) "the block that change altered")
    (is (= #{:c} (h/changed-block-ids (at 3) (at 4))) "the block that change added")))
