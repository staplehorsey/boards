(ns file.model
  "Rules for file items (boards, docs), dispatching on :file-type."
  (:require [app.transit :as transit]
            [items.model.tree :as tree]))

(defn file-type [item] (get-in item [:data :file-type]))

(defmulti orderable-tree-file? file-type)
(defmethod orderable-tree-file? :default [_] true)
(defmethod tree/orderable-tree-item? :file [item] (orderable-tree-file? item))

(defmulti index-file-children? file-type)
(defmethod index-file-children? :default [_] false)
(defmethod tree/index-children? :file [item] (index-file-children? item))

(defmulti can-parent? file-type)
(defmethod can-parent? :default [_] false)

(defn task-container-id [item] (get-in item [:data :task-container-id]))

(defn with-task-container-id [item id]
  (if id (assoc-in item [:data :task-container-id] id) (update item :data dissoc :task-container-id)))

(defn with-font-family [item font-family]
  (if font-family (assoc-in item [:data :font-family] font-family) (update item :data dissoc :font-family)))

(defn new-file
  "A new file item of `file-type` inside `parent`, with `data` merged in.
  Boards start with the Dinsical font and their own task container."
  [parent file-type data]
  (let [item {:item-id (random-uuid)
              :parent-id (:item-id parent)
              :item-type :file
              :created (transit/now)
              :access :readwrite
              :owned? (:owned? parent)
              :data (merge {:title ""} (dissoc data :external-link :password :password-hash) {:file-type file-type})}]
    (cond-> item
      (= :board file-type) (with-font-family "Dinsical")
      (= :board file-type) (with-task-container-id (random-uuid)))))

(defmulti init-file-woc
  "The initial working copy for a file's children, by file type."
  file-type)
(defmethod init-file-woc :default [_] nil)
