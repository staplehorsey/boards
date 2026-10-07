(ns items.removed.state
  "The deleted (removed) items of a file: a tabbed folder's deleted pages, the
  boards, docs and folders a doc or board held and lost, each to restore or
  delete for good. Original: items.removed.state (removed-items: the
  children in the Trash, not deleted for good, newest first; Rgi, Sgi) and the
  aside that shows them (items.removed.views/removed-items, Tzd with width
  360).

      {::open-parent-id id}  ; the file whose deleted items are shown"
  (:require [items.state :as items]
            [items.state.ops :as ops]
            [uni.flow :as flow]))

(defn removed-items
  "Original: Rgi."
  [db parent-id]
  (->> (vals (items/children db parent-id))
       (filter #(and (items/removed? %) (not (items/deleted? %))))
       (sort-by #(str (get-in % [:data :removed])))
       reverse
       vec))

(flow/reg-sub ::removed-items (fn [db parent-id] (removed-items db parent-id)))
(flow/reg-sub ::removed-items-count (fn [db parent-id] (count (removed-items db parent-id))))
(flow/reg-sub ::open-parent-id (fn [db] (::open-parent-id db)))
(flow/reg-sub ::open? (fn [db parent-id] (= parent-id (::open-parent-id db))))

(defn open [db parent-id] (assoc db ::open-parent-id parent-id))
(defn close [db] (dissoc db ::open-parent-id))
(defn toggle [db parent-id] (if (= parent-id (::open-parent-id db)) (close db) (open db parent-id)))

(flow/reg-event ::open open)
(flow/reg-event ::close close)
(flow/reg-event ::toggle toggle)

(flow/reg-event ::restore
                ;; Original: ysc.
                (fn [db item-id] (ops/restore-item db item-id)))

(flow/reg-event ::delete-permanently
                ;; Original: Esc.
                (fn [db item-id]
                  (if-let [item (items/get-item db item-id)]
                    (ops/delete-permanently db item)
                    db)))
