(ns items.dnd-test
  (:require [cljs.test :refer [deftest is]]
            [items.dnd.accept :as dnd]
            [items.state :as items]))

(def section-id #uuid "00000000-0000-4000-8000-000000000001")
(def folder-id #uuid "00000000-0000-4000-8000-000000000002")
(def child-id #uuid "00000000-0000-4000-8000-000000000003")
(def board-id #uuid "00000000-0000-4000-8000-000000000004")

(defn- item [id type parent-id] {:item-id id :item-type type :parent-id parent-id})

(def db
  (reduce (fn [db it] (items/upsert-item db it))
          {}
          [(item section-id :section nil)
           (item folder-id :folder section-id)
           (item child-id :folder folder-id)
           (item board-id :file section-id)]))

(defn- accepts? [dragged target]
  (dnd/can-accept-drop? {:item (items/get-item db target) :dragged-item-ids dragged :db db}))

(deftest boards-can-be-dropped-into-folders
  (is (accepts? [board-id] folder-id)))

(deftest nothing-is-dropped-into-a-board
  (is (not (accepts? [folder-id] board-id))))

(deftest a-folder-is-not-dropped-into-itself-or-below-itself
  (is (not (accepts? [folder-id] folder-id)))
  (is (not (accepts? [folder-id] child-id))))

(deftest every-dragged-item-must-fit
  (is (accepts? [board-id child-id] section-id))
  (is (not (accepts? [board-id folder-id] child-id))))
