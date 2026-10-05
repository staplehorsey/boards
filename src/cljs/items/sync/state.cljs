(ns items.sync.state
  "Tracks which items changed since the last save. The original synchronized
  dirty items with a server; locally the library snapshot is persisted
  instead (see local.library), so only the bookkeeping is kept."
  (:require [uni.flow]))

(defn reset-dirty [db store parent-id]
  (assoc-in db [store parent-id :sync :dirty-item-ids] []))

(defn mark-dirty [db store {:keys [parent-id item-id]}]
  (if parent-id
    (update-in db [store parent-id :sync :dirty-item-ids]
               (fn [ids] (if (some #{item-id} ids) ids (conj (vec ids) item-id))))
    db))

;; The original pushed dirty items to the server here. The local library
;; persists snapshots instead (local.library), so syncing is a no-op.
(defn sync-items [db & _] db)
(uni.flow/reg-event ::sync-items sync-items)

(defn sync-out-in-progress?
  "A parent's sync record is busy writing, or has unsaved (dirty) items."
  [{:keys [lock write? dirty-item-ids]}]
  (or (and lock write?) (boolean (seq dirty-item-ids))))

(uni.flow/reg-sub ::sync-out-in-progress? sync-out-in-progress?)
(uni.flow/reg-sub ::any-sync-out-in-progress?
                  (fn [db] (boolean (some (fn [[_ root]] (sync-out-in-progress? (:sync root))) (:items db)))))

;; Loads the children of a parent from the server when they are not there.
;; Original: ekc (ensure-items). Locally the library is loaded whole, so there
;; is nothing to fetch.
(uni.flow/reg-event ::ensure-items (fn [db & _] db))
