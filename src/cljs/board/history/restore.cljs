(ns board.history.restore
  "Restoring a past version of the board and forking it into a new board
  from history mode. Original: board.history.state/restore-snapshot (IYe) and
  fork-snapshot (HYe)."
  (:require [app.transit]
            [board.history.state :as history]
            [board.object.state.del :as del]
            [board.object.state.upd :as upd]
            [board.undo.state :as undo]
            [file.model :as file]
            [file.state.create :as create]
            [items.state]
            [uni.flow :as flow]))

;; ---------------------------------------------------------------------------
;; Restoring and forking a snapshot

(defn restore-snapshot
  "Makes the board as the selected change had it: objects that differ are
  saved as they were, objects that did not exist are deleted, and history
  mode ends. One undo step. Original: restore-snapshot (IYe)."
  [db pane-id]
  (let [{:keys [file-id selected]} (flow/sub db :board.history.state/session pane-id)
        objects (flow/sub db :board.history.state/selected-snapshot pane-id)]
    (if-not (and file-id selected objects)
      db
      (let [current (flow/sub db :board.history.state/current-objects pane-id)
            db (undo/reg-checkpoint db)
            db (reduce (fn [db [id o]]
                         (if (= o (get current id)) db (upd/update-object db (assoc o :deleted false))))
                       db objects)
            gone (for [[id o] current :when (and (not (contains? objects id)) (not (:deleted o)))] o)
            ;; The tables' heads and rows as they were too (their cells' text).
            then (or (flow/sub db :board.history.state/selected-table-items pane-id) {})
            now (flow/sub db :board.history.state/current-table-items pane-id)
            db (reduce (fn [db [id i]] (if (= i (get now id)) db (upd/update-object db (assoc i :deleted false)))) db then)
            db (reduce (fn [db [id i]] (if (or (contains? then id) (:deleted i)) db (upd/update-object db (assoc i :deleted (app.transit/now)))))
                       db now)]
        (-> (del/delete-objects db gone)
            undo/reg-checkpoint
            (history/exit-history-mode pane-id))))))

(flow/reg-event :board.history.state/restore-snapshot restore-snapshot)

(defn- remap-ids
  "The snapshot's objects with new ids, so a copy can live beside the
  original; references between them follow."
  [objects new-parent]
  (let [ids (into {} (map (fn [id] [id (random-uuid)])) (keys objects))
        swap (fn [id] (get ids id id))]
    (into {} (for [[id o] objects :let [nid (swap id)]]
               [nid (-> o
                        (assoc :item-id nid :parent-id new-parent)
                        (update :data (fn [d] (cond-> d
                                                (:parent-object-id d) (update :parent-object-id swap)
                                                (:from-id d) (update :from-id swap)
                                                (:to-id d) (update :to-id swap)))))]))))

(defn fork-snapshot
  "Makes a new board of the selected change's objects beside this one and
  opens it. Original: fork-snapshot (HYe)."
  [db pane-id]
  (let [{:keys [file-id selected]} (flow/sub db :board.history.state/session pane-id)
        objects (flow/sub db :board.history.state/selected-snapshot pane-id)
        board (flow/sub db :items.state/item file-id)
        parent (flow/sub db :items.state/item (:parent-id board))]
    (if-not (and selected objects parent)
      db
      (let [new-file (file/new-file parent :board (select-keys (:data board) [:title :font-family]))
            db (create/create-file db new-file {})]
        (reduce (fn [db o] (upd/update-object db o)) db (vals (remap-ids objects (:item-id new-file))))))))

(flow/reg-event :board.history.state/fork-snapshot fork-snapshot)
