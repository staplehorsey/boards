(ns items.model.tree
  "Which items keep a user-defined order among their siblings, and where.

  A parent that indexes its children keeps a vindex of their :order keys in
  its working copy under :items.state.tree/index."
  (:require [uni.core.vindex :as vindex]))

(defmulti index-children?
  "Whether items of this type keep an order index of their children."
  :item-type)
(defmethod index-children? :default [_] false)
(defmethod index-children? :section [_] true)
(defmethod index-children? :task-container [_] true)
(defmethod index-children? :task [_] true)
(defmethod index-children? :folder [_] true)
(defmethod index-children? :multipage [_] true)

(defmulti orderable-tree-item?
  "Whether an item of this type takes part in its parent's order."
  :item-type)
(defmethod orderable-tree-item? :default [_] false)
(defmethod orderable-tree-item? :task [_] true)
(defmethod orderable-tree-item? :trash [_] false)
(defmethod orderable-tree-item? :folder [item]
  ;; (An item that sits in a doc as a block has no place in the tree.)
  (and (not= :library (get-in item [:data :folder-type])) (nil? (get-in item [:data :block]))))

(defmulti add-child-by-default-on-top?
  "Whether new children of an item of this type go first rather than last."
  :item-type)
(defmethod add-child-by-default-on-top? :default [_] false)

(defn order [item] (get-in item [:data :order]))

(defn with-order [item key]
  (if key (assoc-in item [:data :order] key) (update item :data dissoc :order)))

(defn moved? [item] (contains? #{:moved :moved-file} (:item-type item)))

(defmulti can-parent?
  "Whether an item of this type can contain items shown in the tree."
  :item-type)
(defmethod can-parent? :default [_] false)
(defmethod can-parent? :section [_] true)
(defmethod can-parent? :task-container [_] true)
(defmethod can-parent? :task [_] true)
(defmethod can-parent? :folder [_] true)
(defmethod can-parent? :trash [_] true)

(defmulti can-be-child?
  "Whether `item` can be a child of `parent`. Original: can-be-child? (KAe)."
  (fn [item _parent] (:item-type item)))
(defmethod can-be-child? :default [_ parent] (can-parent? parent))
;; Folders and multipage files can't go inside a task (nTa).
(defmethod can-be-child? :folder [_ parent] (and (can-parent? parent) (not= :task (:item-type parent))))
(defmethod can-be-child? :multipage [_ parent] (and (can-parent? parent) (not= :task (:item-type parent))))
