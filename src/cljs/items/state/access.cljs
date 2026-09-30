(ns items.state.access
  "Whether the user may change an item."
  (:require [items.state]
            [red.content-size]
            [uni.flow :as flow]))

(defn readwrite? [item] (= :readwrite (:access item)))

;; TODO(port): the original also considers sandbox edits, mobile write
;; permission and private teams (DG, main.js:206818).
(flow/reg-sub ::can-write-content?
              (fn [{:keys [item mini?]}]
                (boolean (and (readwrite? item) (not mini?) (not (get-in item [:data :removed])))))
              (fn [item-id] {:item [:items.state/item item-id] :mini? [:red.content-size/mini?]}))

;; TODO(port): :comment? comes from the item's sharing (Rhc, main.js:206863).
(flow/reg-sub ::can-comment?
              (fn [{:keys [readwrite? comment?]}] (or readwrite? comment?))
              (fn [item-id] {:readwrite? [::readwrite? item-id] :comment? [::comment? item-id]}))
(flow/reg-sub ::readwrite? readwrite? (fn [item-id] [:items.state/item item-id]))
(flow/reg-sub ::comment? (fn [item] (= :comment (:access item))) (fn [item-id] [:items.state/item item-id]))
