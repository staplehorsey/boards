(ns items.state.ops.copy
  "Copying items (Duplicate, Copy to). Original: items.state.ops.copy
  (mAe, new-item-copy qtf; main.js:463470-463500, 510956, 511203).

  The original copies an item's contents with a backend import job. The
  local host adapter (src/bridge.js, over Oze) materializes that job at
  once: the copy's descendants are copied with fresh ids, and references to
  them inside the copied tree are remapped. This does the same."
  (:require [app.transit :as transit]
            [board.state.sync :as board-sync]
            [clojure.walk :as walk]
            [file.model :as file]
            [items.model :as model]
            [items.state :as items]
            [items.state.ops :as ops]
            [items.state.select]
            [items.state.tree :as items.tree]
            [items.url]
            [red.router]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]
            [workspace.state.get]))

(defn- with-backend-import
  "Original: uRa (with rRa)."
  [item source-id]
  (update item :data assoc :backend-import-id source-id :backend-import-job-id (random-uuid) :backend-import-root? true))

(defmulti new-item-copy
  "A new item copying `item` into `parent`. Original: new-item-copy (qtf)."
  (fn [item _parent _db] (:item-type item)))

(defmethod new-item-copy :file [item parent db]
  ;; Original: qtf :file. Library references keep only refreshable library
  ;; files (:library.state/refreshable-library-files), none locally.
  (let [copy (-> {:item-id (random-uuid) :parent-id (:item-id parent) :item-type :file :created (transit/now)
                  :access :readwrite :owned? (:owned? parent)
                  :data (merge {:title ""} (dissoc (:data item) :external-link :password :password-hash :order)
                               {:file-type (file/file-type item)})}
                 (with-backend-import (:item-id item))
                 (update :data dissoc :import-password)
                 (assoc :workspace-id (flow/sub db :items.state/item-head-workspace-id parent))
                 (assoc-in [:data :lib-refs] {})
                 (assoc-in [:data :policy] nil)
                 (file/with-task-container-id (file/task-container-id item)))]
    (if (= (:parent-id item) (:item-id parent))
      (model/rename-item copy (str (model/item-label item) " (copy)"))
      copy)))

(defmethod new-item-copy :folder [item parent db]
  ;; Original: qtf :folder.
  (let [copy (-> {:item-id (random-uuid) :parent-id (:item-id parent) :item-type :folder :created (transit/now)
                  :data (dissoc (:data item) :order) :access :readwrite :owned? (:owned? parent)}
                 (with-backend-import (:item-id item))
                 (update :data dissoc :import-password)
                 (assoc :workspace-id (flow/sub db :items.state/item-head-workspace-id parent)))]
    (if (= (:parent-id item) (:item-id parent))
      (model/rename-item copy (str (model/item-label item) " (copy)"))
      copy)))

;; Original: qtf :multipage (the title is the label, so rename-item's default applies).
(defmethod new-item-copy :multipage [item parent db]
  (let [copy (-> {:item-id (random-uuid) :parent-id (:item-id parent) :item-type :multipage :created (transit/now)
                  :data (dissoc (:data item) :order) :access :readwrite :owned? (:owned? parent)}
                 (with-backend-import (:item-id item))
                 (update :data dissoc :import-password)
                 (assoc :workspace-id (flow/sub db :items.state/item-head-workspace-id parent)))]
    (if (= (:parent-id item) (:item-id parent))
      (model/rename-item copy (str (model/item-label item) " (copy)"))
      copy)))

(defn- descendant-items
  "Every item below `item-id`, parents before children."
  [db item-id]
  (loop [frontier [item-id] out []]
    (if-let [children (seq (mapcat #(vals (items/children db %)) frontier))]
      (recur (map :item-id children) (into out children))
      out)))

(defn- copy-contents
  "Adds copies of `source-id`'s descendants under `copy`, with fresh ids.
  Original: the local Oze (src/bridge.js)."
  [db source-id copy]
  (let [children (descendant-items db source-id)
        remap (into {source-id (:item-id copy)} (map (fn [item] [(:item-id item) (random-uuid)])) children)
        rekey (fn [item] (walk/postwalk #(if (uuid? %) (get remap % %) %) item))
        children (map rekey children)
        objects (filter #(= :object (:item-type %)) children)
        others (remove #(= :object (:item-type %)) children)
        ;; References in the copy itself (its task container…) are remapped too.
        db (items/upsert-item-and-sync db (rekey (items/get-item db (:item-id copy))))
        db (reduce (fn [db item] (-> (items/init-items-parent db item) (items/upsert-item-and-sync item))) db others)
        db (reduce (fn [db item] (items.tree/index-item db item)) db others)
        db (reduce items/upsert-item db objects)]
    (if (seq objects) (board-sync/sync-board! db (:item-id copy)) db)))

(defn- place-after
  "Moves `copy` just after `original` among its siblings. Original: ksc
  (update-item-order). As in the original, this saves `copy` as it was made
  (new-item-copy), before the import job was materialized."
  [db copy original-id]
  (let [index (flow/sub db :items.state.tree/children-index (:parent-id copy))
        key (vindex/key-of index original-id)]
    (if key
      (ops/upsert-item db (assoc-in copy [:data :order] (vindex/key-after-key index key)))
      db)))

(defn copy-item
  "Copies `item` into `parent-id`; with :after-orig? it goes right after the
  original, and with :select? it opens. Original: mAe."
  [db item parent-id & {:keys [select? after-orig?]}]
  (let [parent (flow/sub db :items.state/item parent-id)]
    (if (and item parent)
      (let [made (new-item-copy item parent db)
            ;; The local host materializes the import job at once, and the
            ;; copy no longer refers to it (uRa and wRa with nil, in Oze).
            copy (update made :data dissoc :backend-import-id :backend-import-job-id :backend-import-root?
                         :import-password)
            db (-> (ops/upsert-item db copy)
                   (items/init-items-parent copy)
                   (copy-contents (:item-id item) copy))
            copy (items/get-item db (:item-id copy))
            db (if select?
                 (flow/dispatch-next db :red.router/go (flow/sub db :items.url/labeled-route copy))
                 db)]
        (if after-orig? (place-after db made (:item-id item)) db))
      db)))

(flow/reg-event ::copy-item copy-item)
