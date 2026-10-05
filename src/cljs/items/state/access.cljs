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

;; TODO(port): the original also allows renames for guests who may create files
;; and for tasks, and requires a read-write parent (yhc, main.js:206824).
(flow/reg-sub ::can-rename? identity (fn [item-id] [::can-write-content? item-id]))

;; TODO(port): :can-change-icon? depends on the item type (Phc, main.js:206857).
(flow/reg-sub ::can-edit-icon? identity (fn [item-id] [::can-rename? item-id]))

(flow/reg-sub ::can-move-from? readwrite? (fn [item-id] [:items.state/item item-id]))

;; The item-type rules (items.model can-delete?/can-move?/can-copy?) allow
;; everything except the template library folder, which the local library
;; doesn't have.
(flow/reg-sub ::can-delete?
              (fn [{:keys [can-write-content? readwrite-parent?]}] (boolean (and can-write-content? readwrite-parent?)))
              (fn [item-id] {:can-write-content? [::can-write-content? item-id]
                             :readwrite-parent? [::readwrite? [:items.state/item-parent-id item-id]]}))
(flow/reg-sub ::can-move? (fn [parent _] (readwrite? parent)) (fn [item-id] [:items.state/parent-item item-id]))
(flow/reg-sub ::can-copy? (constantly true))

;; Original: Mhc (an editor below the object limit, which the local app
;; doesn't have).
(flow/reg-sub ::can-duplicate? (fn [parent _] (readwrite? parent)) (fn [item-id] [:items.state/parent-item item-id]))
