(ns common.backlinks.state-test
  (:require [cljs.test :refer [deftest is]]
            [common.backlinks.state :as s]
            [items.state :as items]
            [page.model :as model]))

(def folder #uuid "00000000-0000-4000-8000-0000000000f0")
(def target-id #uuid "00000000-0000-4000-8000-0000000000a1")
(def doc-id #uuid "00000000-0000-4000-8000-0000000000a2")
(def board-id #uuid "00000000-0000-4000-8000-0000000000a3")
(def other-id #uuid "00000000-0000-4000-8000-0000000000a4")

(defn- file [id type title]
  {:item-id id :item-type :file :parent-id folder :data {:file-type type :title title}})

(defn- block [file-id id content]
  (model/block-item {:item-id file-id} id (model/block->data nil {:tag :p :idx "2" :content content})))

(def db
  (-> {}
      (items/init-items-parent {:item-id folder})
      (items/upsert-item (file target-id :board "Target"))
      (items/upsert-item (file doc-id :page "Notes"))
      (items/upsert-item (file board-id :board "Plan"))
      (items/upsert-item (file other-id :page "Other"))
      (items/init-items-parent (file doc-id :page "Notes"))
      (items/init-items-parent (file board-id :board "Plan"))
      (items/init-items-parent (file other-id :page "Other"))
      (items/upsert-item (block doc-id #uuid "00000000-0000-4000-8000-0000000000b1" ["see " [:ref {:item-id target-id} "Target"] " now"]))
      (items/upsert-item (block other-id #uuid "00000000-0000-4000-8000-0000000000b2" ["nothing here"]))
      (items/upsert-item {:item-id #uuid "00000000-0000-4000-8000-0000000000c1" :item-type :object :parent-id board-id
                          :data {:object-type :sticky :content {:x {:tag :p :idx "1" :content [[:ref {:item-id target-id} "Target"]]}}}})))

(deftest the-files-that-mention-an-item-are-its-backlinks
  (let [links (s/backlinks db target-id)]
    (is (= ["Notes" "Plan"] (mapv #(get-in % [:item :data :title]) links)))
    (is (= ["see Target now"] (:excerpts (first links))))
    (is (= ["Target"] (:excerpts (second links))))
    (is (empty? (s/backlinks db other-id)) "nothing mentions the other doc")))

(deftest an-embed-block-is-a-backlink
  (let [db (items/upsert-item db (model/block-item {:item-id other-id} #uuid "00000000-0000-4000-8000-0000000000b3"
                                                    (model/block->data nil {:tag :embed :idx "3" :item-id target-id :content []})))]
    (is (= ["Embedded"] (:excerpts (first (filter #(= other-id (get-in % [:item :item-id])) (s/backlinks db target-id))))))))
