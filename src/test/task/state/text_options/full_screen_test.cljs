(ns task.state.text-options.full-screen-test
  (:require [cljs.test :refer [deftest is]]
            [task.state.text-options.full-screen :as t]
            [task.state.text-options.modal :as m]
            [uni.flow :as flow]))

(deftest full-screen-defaults-and-steps
  (is (= :m (flow/sub {} ::t/font-scale)))
  (is (= :narrow (flow/sub {} ::t/text-width)))
  (is (= {:font-size 18 :line-height 26 :ideal-text-width 700} (flow/sub {} ::t/metrics)))
  (let [d (-> {} t/scale-down t/scale-down t/scale-down)]
    (is (= [:s :wide] [(flow/sub d ::t/font-scale) (flow/sub d ::t/text-width)]))
    (let [u (-> d t/scale-up t/scale-up t/scale-up t/scale-up)]
      (is (= [:l :narrow] [(flow/sub u ::t/font-scale) (flow/sub u ::t/text-width)])))))

(deftest full-screen-is-kept-in-the-users-task-settings
  (is (= :l (get-in (t/set-font-scale {} :l) [:user :data :task :full-screen :font-scale]))))

(deftest modal-defaults-and-steps
  (is (= :m (flow/sub {} ::m/font-scale)))
  (is (= :normal (flow/sub {} ::m/text-width)))
  (let [d (-> {} m/scale-down m/scale-down)]
    (is (= [:s :wide] [(flow/sub d ::m/font-scale) (flow/sub d ::m/text-width)]))
    (let [u (-> d m/scale-up m/scale-up)]
      (is (= [:m :normal] [(flow/sub u ::m/font-scale) (flow/sub u ::m/text-width)]))))
  (is (= :l (get-in (m/set-font-scale {} :l) [:user :data :task :font-scale]))))
