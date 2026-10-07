(ns file.model
  "Rules for file items (boards, docs), dispatching on :file-type."
  (:require [app.transit :as transit]
            [clojure.string]
            [items.model]
            [items.model.tree :as tree]
            [uni.core.str-index :as str-index]))

(defn file-type [item] (get-in item [:data :file-type]))

(defmulti title "A file's title, by file type." file-type)
(defmethod title :default [item]
  (some-> (get-in item [:data :title]) (clojure.string/replace #"\s*[\r\n]\s*" " ")))
(defmethod items.model/item-label :file [item] (title item))

(defmulti orderable-tree-file? file-type)
(defmethod orderable-tree-file? :default [_] true)
(defmethod tree/orderable-tree-item? :file [item] (and (orderable-tree-file? item) (nil? (get-in item [:data :block]))))

(defmulti index-file-children? file-type)
(defmethod index-file-children? :default [_] false)
(defmethod tree/index-children? :file [item] (index-file-children? item))

(defmulti can-parent? file-type)
(defmethod can-parent? :default [_] false)
(defmethod tree/can-parent? :file [item] (can-parent? item))

(defn task-container-id [item] (get-in item [:data :task-container-id]))

(defn with-task-container-id [item id]
  (if id (assoc-in item [:data :task-container-id] id) (update item :data dissoc :task-container-id)))

(defn with-font-family [item font-family]
  (if font-family (assoc-in item [:data :font-family] font-family) (update item :data dissoc :font-family)))

(defn new-page-content
  "The content of a new doc: its (empty) title and the empty paragraph a doc
  ends with. Original: the page's initial document."
  []
  (into {} [[(random-uuid) {:tag :title :content []}]
            [(random-uuid) {:tag :p :idx (str-index/with-site "1") :content []}]]))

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
      (= :board file-type) (with-task-container-id (random-uuid))
      (= :page file-type) (assoc-in [:data :content] (new-page-content)))))

(defmulti init-file-woc
  "The initial working copy for a file's children, by file type."
  file-type)
(defmethod init-file-woc :default [_] nil)

;; Original: the :file method of items.model/item-type-name ($W.pVa).
(defmethod items.model/item-type-name :file [item] (some-> (file-type item) name))

(defmulti set-title "Original: file.model/set-title." (fn [item _title] (file-type item)))
(defmethod set-title :default [item title] (assoc-in item [:data :title] title))
(defmethod items.model/rename-item :file [item title] (set-title item title))
