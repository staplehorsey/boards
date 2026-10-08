(ns board.debug.state.health-test
  (:require [board.debug.state.health :as health]
            [cljs.test :refer [deftest is]]))

(defn- o [id & [parent deleted?]]
  [id (cond-> {:item-id id :item-type :object :data (cond-> {:object-type :shape} parent (assoc :parent-object-id parent))}
        deleted? (assoc :deleted true))])

(deftest an-object-whose-parent-is-missing-or-deleted-is-orphaned
  (let [items (into {} [(o :a) (o :b :a) (o :c :gone) (o :d :e) (o :e nil true)])]
    (is (= #{:c :d} (set (health/orphaned-children-ids items))))))

(deftest a-deleted-object-is-not-an-orphan
  (is (empty? (health/orphaned-children-ids (into {} [(assoc-in (o :a :gone) [1 :deleted] true)])))))

(deftest objects-whose-parents-lead-round-are-a-cycle
  (let [items (into {} [(o :a :b) (o :b :c) (o :c :a) (o :d :a) (o :e)])]
    (is (= [#{:a :b :c}] (health/children-cycles items)) "one cycle, once, without the object that leads into it")))

(deftest an-object-that-is-its-own-parent-is-a-cycle
  (is (= [#{:a}] (health/children-cycles (into {} [(o :a :a)])))))

(deftest a-tree-has-no-cycle
  (is (empty? (health/children-cycles (into {} [(o :a) (o :b :a) (o :c :b)])))))
