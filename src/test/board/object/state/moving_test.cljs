(ns board.object.state.moving-test
  (:require [board.object.state.moving :as moving]
            [board.group.state :as group]
            [cljs.test :refer [deftest is testing]]
            [uni.flow :as flow]))

(def ^:private note {:item-id :a :parent-id :board :data {:object-type :simple-note :rect {:x 0 :y 0 :width 10 :height 10}}})

(deftest fast-moves-move-sprites-by-a-delta
  (let [db {:items {:board {:woc {:items {:a note}}}}}
        move {:file-id :board :all-ids #{:a} :delta {:x 5 :y 6}}]
    (testing "a slow move leaves the sprites alone"
      (is (nil? (flow/sub (moving/set-fast-move db move) ::moving/movement-delta :a))))
    (testing "a fast move gives each moving object its delta"
      (is (= {:x 5 :y 6} (flow/sub (moving/set-fast-move db (assoc move :fast? true)) ::moving/movement-delta :a)))
      (is (nil? (flow/sub (moving/set-fast-move db (assoc move :fast? true)) ::moving/movement-delta :b))))))

(deftest children-can-be-hidden-from-the-canvas
  (let [child {:item-id :c :parent-id :board :data {:parent-object-id :a :rect {:x 0 :y 0 :width 1 :height 1}}}
        db (group/hide-children {} note)]
    (is (true? (flow/sub db :board.group.state/hidden-object? child)))
    (is (false? (flow/sub db :board.group.state/hidden-object? note)))
    (is (false? (flow/sub (group/show-children db note) :board.group.state/hidden-object? child)))))
