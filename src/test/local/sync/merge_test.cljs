(ns local.sync.merge-test
  "The merge rules of syncing local boards with a server (local.sync/plan):
  docs/DISTRIBUTION.md, \"Sync of local boards\"."
  (:require [cljs.test :refer [deftest is testing]]
            [items.sync.wire :as wire]
            [local.sync.merge :as sync]))

(def board-id #uuid "3a794210-7557-47ad-90ea-74531edd5ec3")
(def note-id #uuid "a8d8e84f-a5cd-4760-8dce-e9210b575115")
(def other-id #uuid "b8d8e84f-a5cd-4760-8dce-e9210b575115")
(def new-id #uuid "c8d8e84f-a5cd-4760-8dce-e9210b575115")
(def local-folder #uuid "33333333-3333-4333-8333-333333333333")
(def server-section #uuid "55555555-5555-4555-8555-555555555555")

(def board {:item-id board-id :parent-id local-folder :item-type :file :data {:title "Plan" :file-type :board}})
(defn note [text] {:item-id note-id :parent-id board-id :item-type :object :data {:object-type :simple-note :text text}})

(defn remote
  "A wire item as the server sends it."
  [item & {:keys [parent deleted]}]
  (doto (wire/item->wire item)
    (aset "parent-id" (str (or parent (:parent-id item))))
    (aset "deleted" (when deleted "2026-10-07T00:00:00Z"))
    (aset "stag" 7)))

(def links {board-id {:linked 0}})

(defn base-of
  "The base after both sides agreed on `items`."
  [& items]
  (into {} (for [{:keys [item-id] :as item} items]
             [item-id {:sig (sync/local-signature item (contains? links item-id))
                       :type (name (:item-type item)) :parent (str (:parent-id item))}])))

(deftest canon-ignores-map-order
  (is (= (sync/canon (array-map :a 1 :b {:c 2 :d [1 2]}))
         (sync/canon (array-map :b (array-map :d [1 2] :c 2) :a 1))))
  (is (not= (sync/canon {:a [1 2]}) (sync/canon {:a [2 1]})))
  (is (= (sync/canon #{:x :y}) (sync/canon #{:y :x}))))

(deftest a-root-signs-the-same-wherever-it-is
  (is (= (sync/local-signature board true)
         (sync/remote-signature (remote board :parent server-section) true))))

(deftest new-local-boards-are-pushed
  (let [{:keys [push apply conflicts delete]} (sync/plan {:base {} :links links} {board-id board note-id (note "a")} [])]
    (is (= #{board-id note-id} (set (map :item-id push))))
    (is (empty? apply))
    (is (empty? conflicts))
    (is (empty? delete))))

(deftest our-own-writes-coming-back-change-nothing
  (let [s {:base (base-of board (note "a")) :links links}
        result (sync/plan s {board-id board note-id (note "a")} [(remote board :parent server-section) (remote (note "a"))])]
    (is (empty? (:push result)))
    (is (empty? (:apply result)))
    (is (empty? (:conflicts result)))))

(deftest changed-here-only-is-pushed
  (let [result (sync/plan {:base (base-of board (note "a")) :links links} {board-id board note-id (note "b")} [])]
    (is (= [note-id] (map :item-id (:push result))))))

(deftest changed-there-only-is-applied
  (let [result (sync/plan {:base (base-of board (note "a")) :links links} {board-id board note-id (note "a")} [(remote (note "b"))])]
    (is (= [(str note-id)] (map #(aget % "item-id") (:apply result))))
    (is (empty? (:push result)))
    (is (= (sync/remote-signature (remote (note "b")) false) (get-in result [:base note-id :sig])))))

(deftest changed-in-both-keeps-ours-and-theirs
  (let [result (sync/plan {:base (base-of board (note "a")) :links links} {board-id board note-id (note "mine")} [(remote (note "theirs"))])]
    (testing "ours is written"
      (is (= [note-id] (map :item-id (:push result)))))
    (testing "theirs is kept as a conflict, not applied"
      (is (empty? (:apply result)))
      (is (= [note-id] (map :item-id (:conflicts result)))))))

(deftest the-same-change-on-both-sides-is-no-conflict
  (let [result (sync/plan {:base (base-of board (note "a")) :links links} {board-id board note-id (note "b")} [(remote (note "b"))])]
    (is (empty? (:conflicts result)))
    (is (empty? (:push result)))
    (is (empty? (:apply result)))))

(deftest an-edit-beats-a-delete
  (testing "deleted there, edited here: ours goes back"
    (let [result (sync/plan {:base (base-of board (note "a")) :links links} {board-id board note-id (note "b")}
                            [(remote (note "a") :deleted true)])]
      (is (= [note-id] (map :item-id (:push result))))))
  (testing "deleted here (a tombstone), edited there: theirs comes back"
    (let [result (sync/plan {:base (base-of board (note "a")) :links links} {board-id board note-id (assoc (note "a") :deleted true)}
                            [(remote (note "b"))])]
      (is (= [(str note-id)] (map #(aget % "item-id") (:apply result))))
      (is (empty? (:push result)))))
  (testing "gone here, edited there: theirs comes back"
    (let [result (sync/plan {:base (base-of board (note "a")) :links links} {board-id board} [(remote (note "b"))])]
      (is (= [(str note-id)] (map #(aget % "item-id") (:apply result))))
      (is (empty? (:delete result))))))

(deftest gone-here-is-deleted-there
  (let [result (sync/plan {:base (base-of board (note "a")) :links links} {board-id board} [])]
    (is (= [note-id] (map :item-id (:delete result))))))

(deftest new-items-inside-linked-boards-are-ours
  (let [known #{board-id note-id}
        mine (remote {:item-id new-id :parent-id board-id :item-type :object :data {}})
        nested (remote {:item-id #uuid "d8d8e84f-a5cd-4760-8dce-e9210b575115" :parent-id new-id :item-type :object :data {}})
        theirs (remote {:item-id other-id :parent-id server-section :item-type :file :data {}})]
    (is (= [(str new-id) "d8d8e84f-a5cd-4760-8dce-e9210b575115"]
           (map #(aget % "item-id") (sync/ours [mine theirs nested] known))))))
