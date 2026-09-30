(ns board.canvas.pointer.machine-test
  (:require [board.canvas.pointer.machine :as m]
            [cljs.test :refer [deftest is testing]]))

(defn- run
  "Feeds `events` through the machine from the initial state; returns
  [final-state effects-of-each-event]."
  [events]
  (reduce (fn [[state effects] event]
            (let [{s :state e :effects} (m/transition state event)]
              [s (conj effects e)]))
          [m/initial-state []]
          events))

(deftest click-on-background
  (let [[state effects] (run [{:type :press :button 0 :pos {:x 10 :y 10}}
                              {:type :surface-press :button 0 :pos {:x 10 :y 10} :selection-baseline #{}}
                              {:type :release :button 0 :pos {:x 11 :y 10}}])]
    (is (= :ready (:phase state)))
    (is (= [[:click-background {:shift? false}]] (last effects)))))

(deftest drag-selects
  (let [[state effects] (run [{:type :press :button 0 :pos {:x 0 :y 0}}
                              {:type :surface-press :button 0 :pos {:x 0 :y 0} :selection-baseline #{:a}}
                              {:type :move :pos {:x 2 :y 2} :buttons 1}
                              {:type :move :pos {:x 20 :y 30} :buttons 1}
                              {:type :release :button 0 :pos {:x 20 :y 30}}])]
    (testing "below the threshold nothing happens"
      (is (= [] (nth effects 2))))
    (is (= [[:select-start {:origin {:x 0 :y 0} :baseline #{:a}}]
            [:auto-pan :start]
            [:select-update {:pos {:x 20 :y 30} :shift? false}]]
           (nth effects 3)))
    (is (= [[:select-end] [:auto-pan :stop] [:suppress-click {:button 0}]] (last effects)))
    (is (= :ready (:phase state)))))

(deftest middle-button-pans
  (let [[state effects] (run [{:type :press :button 1 :pos {:x 5 :y 5} :can-pan? true}
                              {:type :move :pos {:x 50 :y 5} :buttons 4}
                              {:type :release :button 1 :pos {:x 50 :y 5}}])]
    (is (= [[:take-press] [:pan-start {:button 1 :pos {:x 5 :y 5} :transient? true}]] (first effects)))
    (is (= [[:pan-to {:x 50 :y 5}]] (second effects)))
    (is (= :pan-end (ffirst (last effects))))
    (is (= :ready (:phase state)))))

(deftest delegated-move
  (let [[state effects] (run [{:type :press :button 0 :pos {:x 0 :y 0}}
                              {:type :delegate-start :button 0 :pos {:x 0 :y 0} :family :move}
                              {:type :move :pos {:x 30 :y 0} :buttons 1}
                              {:type :release :button 0 :pos {:x 30 :y 0}}])]
    (is (= [[:delegate-move]] (nth effects 2)))
    (is (= [[:delegate-finish {:reason :release}]] (last effects)))
    (is (= :ready (:phase state)))
    (is (nil? (:blocking-press state)))))

(deftest escape-cancels-delegation
  (let [[_ effects] (run [{:type :press :button 0 :pos {:x 0 :y 0}}
                          {:type :delegate-start :button 0 :pos {:x 0 :y 0} :family :move}
                          {:type :escape}])]
    (is (= [[:delegate-cancel {:reason :escape}]] (last effects)))))

(deftest lost-release-while-dragging
  (let [[state effects] (run [{:type :press :button 0 :pos {:x 0 :y 0}}
                              {:type :surface-press :button 0 :pos {:x 0 :y 0}}
                              {:type :move :pos {:x 20 :y 20} :buttons 1}
                              {:type :move :pos {:x 30 :y 30} :buttons 0}])]
    (is (= [[:select-cancel {:baseline #{}}] [:auto-pan :stop]] (last effects)))
    (is (= :ready (:phase state)))
    (is (nil? (:blocking-press state)))))

(deftest space-arms-panning
  (let [[state effects] (run [{:type :space-down}
                              {:type :press :button 0 :pos {:x 0 :y 0} :can-pan? true}])]
    (is (= [[:arm]] (first effects)))
    (is (= :panning (:phase state)))
    (is (true? (get-in state [:gesture :transient?])))))
