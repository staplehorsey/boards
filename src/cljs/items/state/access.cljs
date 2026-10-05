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

(defn- type-can-rename?
  "Original: items.model/can-rename? (jnm): not the library folder nor a
  board's defaults file (file.model/can-rename-file?, Epm)."
  [item]
  (case (:item-type item)
    :folder (not= :library (get-in item [:data :folder-type]))
    :file (not= :defaults (get-in item [:data :file-type]))
    true))

(flow/reg-sub ::can-rename?
              ;; Original: yhc. Locally the user is never a guest, so the guest
              ;; rules (guests-can-create-files, tasks) always pass.
              (fn [{:keys [item can-write? parent]}]
                (boolean (and item (type-can-rename? item) can-write? (readwrite? parent))))
              (fn [item-id] {:item [:items.state/item item-id]
                             :can-write? [::can-write-content? item-id]
                             :parent [:items.state/item [:items.state/item-parent-id item-id]]}))

;; TODO(port): :can-change-icon? depends on the item type (Phc, main.js:206857).
(flow/reg-sub ::can-edit-icon? identity (fn [item-id] [::can-rename? item-id]))
