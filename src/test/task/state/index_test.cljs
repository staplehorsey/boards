(ns task.state.index-test
  (:require [cljs.test :refer [deftest is]]
            [items.model :as items-model]
            [items.state :as items]
            [task.state.index :as idx]))

(def folder #uuid "00000000-0000-4000-8000-0000000000f0")
(def home #uuid "00000000-0000-4000-8000-0000000000a1")
(def container #uuid "00000000-0000-4000-8000-0000000000a2")
(def task-id #uuid "00000000-0000-4000-8000-0000000000a3")
(def other #uuid "00000000-0000-4000-8000-0000000000a4")
(def doc #uuid "00000000-0000-4000-8000-0000000000a5")
(def card-other #uuid "00000000-0000-4000-8000-0000000000c2")
(def embed-block #uuid "00000000-0000-4000-8000-0000000000c3")

(defn- file [id type] {:item-id id :item-type :file :parent-id folder :data {:file-type type :title "T"}})

(def task {:item-id task-id :item-type :task :parent-id container :data {:title "Write the plan"}})

(def db
  (-> {}
      (items/init-items-parent {:item-id folder})
      (items/upsert-item (file home :board))
      (items/upsert-item (file other :board))
      (items/upsert-item (file doc :page))
      (items/init-items-parent (file home :board))
      (items/init-items-parent (file other :board))
      (items/init-items-parent (file doc :page))
      (items/upsert-item {:item-id container :item-type :task-container :parent-id home :data {}})
      (items/init-items-parent {:item-id container})
      (items/upsert-item task)
      ;; its own card, a card of it on the other board, and an embed in the doc
      (items/upsert-item {:item-id #uuid "00000000-0000-4000-8000-0000000000c1" :item-type :object :parent-id home
                          :data {:object-type :task :task-ref {:item-id task-id}}})
      (items/upsert-item {:item-id card-other :item-type :object :parent-id other
                          :data {:object-type :task :task-ref {:item-id task-id}}})
      (items/upsert-item {:item-id embed-block :item-type :block :parent-id doc
                          :data {:tag :embed :item-id task-id}})))

(deftest a-task-is-referenced-away-from-its-own-board
  (is (= #{other doc} (idx/item-ids-referencing-task-id db task-id)))
  (is (= #{card-other embed-block} (idx/referencing-item-ids db task-id)))
  (is (= {task-id #{card-other}} (idx/task-references-for-parent-id db other)))
  (is (= #{container} (idx/referenced-task-container-ids db doc)))
  (is (empty? (idx/task-references-for-parent-id db home)) "its own card is not a reference"))

(deftest a-link-names-a-task-by-its-slug
  (let [url (str "http://localhost:8000/" (items-model/item-slug task))]
    (is (= task-id (:item-id (idx/task-from-url db url))))
    (is (nil? (idx/task-from-url db "http://localhost:8000/nothing-here-xx")))
    (is (nil? (idx/task-from-url db "https://example.com/page")))))
