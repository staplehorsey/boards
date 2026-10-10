(ns items.state
  "The item store: workspaces, sections, folders, files (boards), task
  containers, and board objects are all items.

  Items are grouped by parent, mirroring the original app-db layout:

      {:items {parent-id {:woc {:items {item-id item} ...}   ; working copy
                          :sync {:lock false :dirty-item-ids #{} ...}
                          :loaded? true}}
       :item-ids {item-id {:item-id .. :item-type .. :parent-id .. :stag ..}}}

  The workspace item itself lives under the `nil` parent. `:item-ids` (the
  \"heads\") is a flat index for finding an item's parent without scanning."
  (:require [items.sync.state :as sync]
            [page.model :as page-model]
            [uni.flow :as flow]))

(defn item-path [parent-id item-id] [:items parent-id :woc :items item-id])

(defn get-item
  "The item with `item-id`, looked up through the head index."
  [db item-id]
  (when-let [{:keys [parent-id]} (get-in db [:item-ids item-id])]
    (get-in db (item-path parent-id item-id))))

(defn children
  "Items whose parent is `parent-id`, as a map of id -> item."
  [db parent-id]
  (get-in db [:items parent-id :woc :items]))

(defn all-items [db]
  (mapcat (comp vals :items :woc) (vals (:items db))))

(defn item-type [item] (:item-type item))
(defn deleted? [item] (boolean (:deleted item)))
(defn removed? [item] (some? (get-in item [:data :removed])))

(defn register-head
  "Indexes the item's identity fields under :item-ids."
  [db {:keys [item-id] :as item}]
  (assoc-in db [:item-ids item-id] (select-keys item [:item-id :item-type :parent-id :stag])))

(defn- upsert-one [db {:keys [parent-id item-id] :as item} is-synced?]
  (cond-> (-> (register-head db item)
              (assoc-in (item-path parent-id item-id) item))
    (and is-synced? parent-id) (assoc-in [:items parent-id :sync :items item-id] item)
    ;; A board's theme item is found through its parent. Original: UCc, run by
    ;; the item type's did-load hook (ZCc).
    (and parent-id (= :theme (:item-type item)) (not (:deleted item)))
    (assoc-in [:items parent-id :woc :theme-item-id] item-id)))

(defn upsert-item
  "Adds or replaces `item` under its parent. With `:is-synced?` the item is
  also recorded as the last synchronized version."
  [db item & {:keys [is-synced?]}]
  (upsert-one db item is-synced?))

(defmulti init-items-parent-type
  "Type-specific working-copy state for a container, e.g. a board's object indexes."
  (fn [_db item] (item-type item)))

(defmethod init-items-parent-type :default [db _] db)

(defn init-items-parent
  "Resets the container for `item`'s children: an empty working copy, an
  unlocked sync record with no dirty items, and the loaded flag. Containers
  are initialized before their children are added."
  [db {:keys [item-id] :as item}]
  (-> db
      ;; A doc keeps the blocks it already has: its working copy is not reset.
      (assoc-in [:items item-id :woc :items] (if (page-model/page-file? item) (get-in db [:items item-id :woc :items] {}) {}))
      (assoc-in [:items item-id :sync] {:lock false})
      (sync/reset-dirty :items item-id)
      (assoc-in [:items item-id :loaded?] true)
      (init-items-parent-type item)))

(defn upsert-item-and-sync
  "Upserts `item` and marks it dirty for synchronization."
  [db item]
  (-> (upsert-item db item)
      (sync/mark-dirty :items item)))

;; ---------------------------------------------------------------------------
;; Subscriptions

(flow/reg-sub ::item-heads :item-ids)
(flow/reg-sub ::item-head (fn [heads item-id] (get heads item-id)) [::item-heads])
(flow/reg-sub ::item-parent-id (fn [head _] (:parent-id head)) (fn [item-id] [::item-head item-id]))
(flow/reg-sub ::synced-item?
              (fn [{:keys [item-type stag]} _] (or (some? stag) (= :workspace item-type) (= :section item-type)))
              (fn [item-id] [::item-head item-id]))
(flow/reg-sub ::parent-roots :items)
(flow/reg-sub ::parent-root (fn [roots parent-id] (get roots parent-id)) [::parent-roots])
(flow/reg-sub ::parent-woc (fn [root _] (:woc root)) (fn [parent-id] [::parent-root parent-id]))
(flow/reg-sub ::parent-children (fn [woc _] (:items woc)) (fn [parent-id] [::parent-woc parent-id]))
(flow/reg-sub ::children-by-kind
              ;; A parent's children by [item-type object-type], each kind a map by id. A
              ;; subscription of one kind (a board's frames, its attachments, its comments)
              ;; doesn't run again when an item of another kind changes (a note being typed into).
              (fn [children _]
                (persistent!
                 (reduce-kv (fn [m id o]
                              (let [k [(:item-type o) (get-in o [:data :object-type])]]
                                (assoc! m k (assoc (get m k {}) id o))))
                            (transient {}) children)))
              (fn [parent-id] [::parent-children parent-id]))
(flow/reg-sub ::children-of-kind
              (fn [by-kind _ item-type object-type] (get by-kind [item-type object-type] {}))
              (fn [parent-id & _] [::children-by-kind parent-id]))
(flow/reg-sub ::parent-children-ids (fn [children _] (keys children)) (fn [parent-id] [::parent-children parent-id]))
(flow/reg-sub ::children-loaded?
              (fn ([db parent-id] (get-in db [:items parent-id :loaded?]))
                ([db store parent-id] (get-in db [store parent-id :loaded?]))))

(flow/reg-sub ::item
              (fn ([children item-id] (get children item-id))
                ([children _parent-id item-id] (get children item-id)))
              (fn ([item-id] [::parent-children [::item-parent-id item-id]])
                ([parent-id _item-id] [::parent-children parent-id])))

(flow/reg-sub ::item-f
              (fn [item _item-id f & args] (apply f item args))
              (fn [item-id & _] [::item item-id]))

(flow/reg-sub ::parent-id (fn [head _] (:parent-id head))
              (fn [item-or-id] [::item-head (if (map? item-or-id) (:item-id item-or-id) item-or-id)]))
(flow/reg-sub ::parent-item (fn [item _] item) (fn [item-or-id] [::item [::parent-id item-or-id]]))
;; Walks up the heads to the workspace. `seen` guards against cycles.
(flow/reg-sub ::item-head-workspace-id'
              (fn [workspace-id _ _] workspace-id)
              (fn [{:keys [item-id item-type parent-id]} seen]
                (when (contains? seen item-id)
                  (throw (js/Error. "Item cycle detected in item-head-workspace-id")))
                (cond
                  (= :workspace item-type) item-id
                  parent-id [::item-head-workspace-id' [::item-head parent-id] (conj seen item-id)]
                  :else nil)))
(flow/reg-sub ::item-head-workspace-id (fn [workspace-id _] workspace-id)
              (fn [head] [::item-head-workspace-id' head #{}]))
(flow/reg-sub ::item-workspace-id (fn [workspace-id _] workspace-id)
              (fn [item-id] [::item-head-workspace-id [::item-head item-id]]))

