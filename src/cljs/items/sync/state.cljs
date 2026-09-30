(ns items.sync.state
  "Tracks which items changed since the last save. The original synchronized
  dirty items with a server; locally the library snapshot is persisted
  instead (see local.library), so only the bookkeeping is kept.")

(defn reset-dirty [db store parent-id]
  (assoc-in db [store parent-id :sync :dirty-item-ids] []))

(defn mark-dirty [db store {:keys [parent-id item-id]}]
  (if parent-id
    (update-in db [store parent-id :sync :dirty-item-ids]
               (fn [ids] (if (some #{item-id} ids) ids (conj (vec ids) item-id))))
    db))
