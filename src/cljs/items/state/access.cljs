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

;; :comment? is the item's comment-only access (Rhc). Original: cRa.
(flow/reg-sub ::can-comment?
              (fn [{:keys [readwrite? comment?]}] (or readwrite? comment?))
              (fn [item-id] {:readwrite? [::readwrite? item-id] :comment? [::comment? item-id]}))
(flow/reg-sub ::readwrite? readwrite? (fn [item-id] [:items.state/item item-id]))
(flow/reg-sub ::comment? (fn [item] (= :comment (:access item))) (fn [item-id] [:items.state/item item-id]))

;; TODO(port): the original also allows renames for guests who may create files
;; and for tasks, and requires a read-write parent (yhc, main.js:206824).
(flow/reg-sub ::can-rename? identity (fn [item-id] [::can-write-content? item-id]))

(defn can-change-icon?
  "Whether an item's type has an icon to change. Original: items.icon.model/
  can-change-icon? (iom) with file.model's :can-change-icon? info (Oqm): every
  file type but the workspace default theme; folders and tabbed folders except
  the template library; sections of a team."
  [item]
  (case (:item-type item)
    :file (not= :defaults (get-in item [:data :file-type]))
    (:folder :multipage) (not= :library (get-in item [:data :folder-type]))
    :section (some? (get-in item [:data :team-id]))
    false))

(flow/reg-sub ::can-edit-icon?
              ;; Original: Phc.
              (fn [{:keys [item can-rename?]}] (and (can-change-icon? item) can-rename?))
              (fn [item-id] {:item [:items.state/item item-id] :can-rename? [::can-rename? item-id]}))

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
