(ns items.sync.wire
  "Items as the Boards server stores and sends them (docs/SERVER.md, \"item
  wire format\"):

      {item-id, workspace-id, parent-id, item-type, data, title, stag,
       created, updated, deleted}

  where `data` is the transit-JSON of the item's :data (the server writes
  the root items it creates as plain JSON) and `title` a plain copy of its
  name for search."
  (:require [app.transit :as transit]
            [items.model]
            [clojure.string :as str]))

(defn decode-data
  "An item's :data from its wire form."
  [s]
  (cond
    (str/blank? s) {}
    ;; Root items made by the server carry plain JSON.
    (str/starts-with? s "{") (js->clj (js/JSON.parse s) :keywordize-keys true)
    :else (let [data (transit/read s)] (if (map? data) data {}))))

(defn- parse-time
  "A server timestamp (RFC 3339, microseconds) as the client's DateTime."
  [s]
  (when (string? s) (transit/parse-date-time (str/replace s #"(\.\d{3})\d+" "$1"))))

(def ^:private tree-types #{:workspace :section :trash :folder :file :multipage})

(defn- stamped
  "`data` with the server's last write of the item: when (the item's `updated` column) and, when the
  server says, who (`updated-by`). The original's server keeps them in the item's data, where the
  folder's Modified and By columns, the sort by modifier and the item info read them."
  [data updated updated-by]
  (cond-> data
    updated (assoc :updated updated)
    updated-by (assoc :updated-by updated-by)))

(defn wire->item
  "The client's item for wire item `w` (a JS object), in workspace
  `workspace-id`; `access` (:readwrite or :read) applies to the item tree."
  [^js w workspace-id access]
  (let [item-type (keyword (aget w "item-type"))
        deleted (aget w "deleted")
        created (aget w "created")]
    (cond-> {:item-id (uuid (aget w "item-id"))
             :parent-id (some-> (aget w "parent-id") uuid)
             :item-type item-type
             :stag (aget w "stag")
             :data (cond-> (decode-data (aget w "data"))
                     (and (#{:file :folder :multipage} item-type) (parse-time (aget w "updated")))
                     (stamped (parse-time (aget w "updated")) (some-> (aget w "updated-by") uuid)))}
      (#{:workspace :section :trash} item-type) (assoc :workspace-id workspace-id)
      (tree-types item-type) (assoc :access access)
      ;; (A doc's blocks have the access of the doc.)
      (= :block item-type) (assoc :access access :owned? true)
      (#{:workspace :section :folder :file :multipage} item-type) (assoc :owned? true)
      (and created (#{:file :folder :object} item-type)) (assoc :created (parse-time created))
      deleted (assoc :deleted (parse-time deleted)))))

(defn item-title [{:keys [data]}]
  (let [t (or (:title data) (:name data))] (if (string? t) t "")))

(def writable-types
  "Item types the server accepts from clients."
  #{:folder :file :object :block :section :trash :task-container :task :multipage :comment :template :timer :theme
    ;; A table's head and rows (its columns, and the text of its cells), in a board or a doc.
    :tb-head :tb-row})

(defn item->wire
  "The write for `item`: {item-id, parent-id, item-type, data, title, deleted}."
  [item]
  (let [{:keys [item-id parent-id item-type data deleted] :as item} (items.model/persisted item)]
  #js {"item-id" (str item-id)
       "parent-id" (some-> parent-id str)
       "item-type" (name item-type)
       "data" (transit/write (or data {}))
       "title" (item-title item)
       "deleted" (boolean deleted)
       ;; Undeleting something the server has deleted says so: a write that doesn't
       ;; leaves a deletion as it is (server/src/items.rs).
       "restore" (boolean (:sync/restore item))}))

(def diffable-types
  "The items written as diffs of their data: a doc's blocks (its text is a map of characters), board
  objects, tasks, comments and the tree's files, folders and multipage files (their fields change on
  their own: a rename while a move). Original: the :updated changes of items.sync."
  #{:block :object :task :comment :file :folder :multipage})

(defn item->diff-wire
  "The write of `item` as the diff `d` of its data against the version with stag `base`: what changed
  in it, not all of it. The server applies it to what it has (server/src/diff.rs)."
  [{:keys [item-id parent-id item-type] :as item} d base]
  #js {"item-id" (str item-id)
       "parent-id" (some-> parent-id str)
       "item-type" (name item-type)
       "diff" (transit/write d)
       "base" base
       "title" (item-title item)
       "deleted" false
       "restore" (boolean (:sync/restore item))})

(defn same-content?
  "Whether `a` and `b` would be written the same."
  [a b]
  (and (identical? (:data a) (:data b))
       (= (:parent-id a) (:parent-id b))
       (= (:item-type a) (:item-type b))
       (= (boolean (:deleted a)) (boolean (:deleted b)))))
