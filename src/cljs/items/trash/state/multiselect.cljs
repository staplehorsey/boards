(ns items.trash.state.multiselect
  "Selecting, restoring and deleting items in the Trash. Original:
  items.trash.state.multiselect (Qoi-Xoi; main.js:354792-354827, 508295-508303)."
  (:require [folder.multiselect.state :as multiselect]
            [items.state :as items]
            [items.state.ops :as ops]
            [items.trash.state :as trash]
            [uni.flow :as flow]))

(flow/reg-sub ::pinned-item-ids (fn [trash _] (trash/pinned-item-ids trash)) [:items.trash.state/trash])

(defn- in-trash?
  "Original: Poi."
  [item]
  (and item (items/removed? item) (not (items/deleted? item))))

(flow/reg-sub ::all-items-in-trash
              (fn [db] (filter in-trash? (map #(items/get-item db %) (flow/sub db ::pinned-item-ids)))))

(flow/reg-sub ::all-items-selected?
              (fn [{:keys [selected-item-ids items]}] (every? (set selected-item-ids) (map :item-id items)))
              (fn [pane-id] {:selected-item-ids [:folder.multiselect.state/selected-item-ids pane-id]
                             :items [::all-items-in-trash]}))

(defn select-all
  "Original: Toi."
  [db pane-id]
  (multiselect/set-selected-item-ids db (map :item-id (flow/sub db ::all-items-in-trash)) pane-id))

(flow/reg-event ::select-all select-all)

(defn restore-selected-items
  "Original: Voi."
  [db pane-id]
  (-> (ops/restore-items db (flow/sub db :folder.multiselect.state/selected-item-ids pane-id))
      (multiselect/clear-selection pane-id)))

(flow/reg-event ::restore-selected-items restore-selected-items)

(defn perm-delete-selected-items
  "Original: Woi."
  [db pane-id]
  (reduce (fn [db id]
            (if-let [item (items/get-item db id)]
              (ops/delete-permanently (multiselect/deselect-item db id pane-id) item)
              db))
          db
          (flow/sub db :folder.multiselect.state/selected-item-ids pane-id)))

(flow/reg-event ::perm-delete-selected-items perm-delete-selected-items)

(defn empty-trash
  "Original: Xoi."
  [db]
  (let [db (reduce ops/delete-permanently db (flow/sub db ::all-items-in-trash))]
    (if-let [trash (items/get-item db (flow/sub db :items.trash.state/trash-id))]
      (ops/upsert-item db (assoc-in trash [:data :pinned-items] {}))
      db)))

(flow/reg-event ::empty-trash empty-trash)
