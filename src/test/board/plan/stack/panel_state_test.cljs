(ns board.plan.stack.panel-state-test
  (:require [board.plan.stack.panel-state :as panel]
            [cljs.test :refer [deftest is]]
            [uni.flow :as flow]))

(def ^:private stack {:item-id :s :parent-id :board :item-type :object :data {:object-type :stack :rect {:x 0 :y 0 :width 9 :height 9}}})
(def ^:private card {:item-id :c :parent-id :board :item-type :object
                     :data {:object-type :task :parent-object-id :s :rect {:x 1 :y 1 :width 2 :height 2}}})
(def ^:private db {:items {:board {:woc {:items {:s stack :c card}}}}
                   :item-ids {:s {:parent-id :board} :c {:parent-id :board}}})

(deftest the-stack-hides-its-cards-while-its-panel-is-open
  (let [open (panel/open-panel db :s)]
    (is (true? (flow/sub open :board.group.state/hidden-object? card)))
    (is (false? (flow/sub open :board.group.state/hidden-object? stack)))
    (is (false? (flow/sub (panel/close-panel open) :board.group.state/hidden-object? card)))))
