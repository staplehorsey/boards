(ns board.history.restore
  "Restoring a past version of the board and forking it into a new board
  from history mode. Original: board.history.state/restore-snapshot (IYe) and
  fork-snapshot (HYe)."
  (:require [app.transit]
            [board.history.state :as history]
            [board.object.render :as render]
            [board.object.state.del :as del]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.undo.state :as undo]
            [file.model :as file]
            [file.state.create :as create]
            [items.state]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

;; ---------------------------------------------------------------------------
;; Restoring and forking a snapshot

(defn- restored
  "Item `then` (as the selected change had it) put back on `now` (as it is):
  a live item takes the snapshot's data and stays itself; a deleted or
  missing one comes back as the snapshot has it. Either way it is not
  deleted: without :deleted at all, as every other undelete leaves it (the
  canvas draws only objects with no :deleted, draw/deleted?). Original: the
  :object method of board.history.hooks/restore-item (BVe), which assocs
  :deleted nil."
  [then now]
  (-> (if (and now (not (:deleted now))) (assoc now :data (:data then)) then)
      (dissoc :deleted :sync/restore)))

(defn- order-free
  "`object` at its order key, or beside it when another object of the board
  now holds that key. Original: VJ's uOb (vindex/free-key)."
  [db {:keys [parent-id item-id] :as object}]
  (let [index (get-in db [:items parent-id :woc :object-index])
        key (get-in object [:data :order])]
    (if (and index (vector? key))
      (assoc-in object [:data :order] (vindex/free-key index item-id key))
      object)))

(defn- drawn
  "`objects` of board `board-id`, drawn again against the board as it will be
  with them (connectors route to the objects they join, which may be coming
  too; a table draws from its rows). A version an agent wrote has no drawing
  of its own. Original: VJ and TJ render what they save. Items of `elsewhere`
  (by id) stand in for what the board lacks."
  [db board-id objects & [elsewhere]]
  (let [ctx (cond-> (placeholder/render-context
                     (reduce (fn [db o] (assoc-in db [:items board-id :woc :items (:item-id o)] o)) db objects)
                     board-id)
              elsewhere (update :lookup (fn [lookup] #(or (lookup %) (get elsewhere %)))))]
    (for [o objects]
      (try (render/render-object o ctx)
           (catch :default e (js/console.warn "Could not render object" e) o)))))

(defn restore-snapshot
  "Makes the board as the selected change had it: objects it did not have
  (or had deleted) are deleted, and the others are put back as they were,
  drawn again (an object an agent wrote has no drawing of its own, a table
  is drawn from its rows), at a free order key. History mode ends. One undo
  step. Original: restore-snapshot (IYe) with CVe: delete-item for what
  goes, then restore-item (BVe: TJ for a live object, VJ for one that is
  back) for each of the snapshot's."
  [db pane-id]
  (let [{:keys [file-id selected]} (flow/sub db :board.history.state/session pane-id)
        snapshot (flow/sub db :board.history.state/selected-snapshot pane-id)]
    (if-not (and file-id selected snapshot)
      db
      (let [then (into {} (remove (comp :deleted val)) snapshot)
            current (flow/sub db :board.history.state/current-objects pane-id)
            item (fn [db id] (get-in db [:items file-id :woc :items id]))
            db (undo/reg-checkpoint db)
            ;; What the change did not have goes first, freeing its order keys.
            db (del/delete-objects db (for [[id o] current :when (and (not (contains? then id)) (not (:deleted o)))] o))
            ;; The tables' heads and rows as they were (their cells' text), before the
            ;; tables are drawn from them.
            then-table (into {} (remove (comp :deleted val))
                             (or (flow/sub db :board.history.state/selected-table-items pane-id) {}))
            now-table (flow/sub db :board.history.state/current-table-items pane-id)
            db (reduce (fn [db [id i]]
                         (let [now (get now-table id)]
                           (if (= i now) db (upd/update-object db (restored i now)))))
                       db then-table)
            db (reduce (fn [db [id i]]
                         (if (or (contains? then-table id) (:deleted i)) db
                             (upd/update-object db (assoc i :deleted (app.transit/now)))))
                       db now-table)
            back (for [[id o] then
                       :let [now (item db id)]
                       :when (not= o now)]
                   (order-free db (restored o now)))
            db (reduce upd/update-object db (drawn db file-id back))]
        (-> db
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
            board-id (:item-id new-file)
            db (create/create-file db new-file {})
            copies (vals (remap-ids (into {} (remove (comp :deleted val)) objects) board-id))]
        ;; (A table's copy keeps to the rows it had: they are not copied, and it is
        ;; drawn from them as the change had them.)
        (reduce (fn [db o] (upd/update-object db o)) db
                (drawn db board-id copies (flow/sub db :board.history.state/selected-table-items pane-id)))))))

(flow/reg-event :board.history.state/fork-snapshot fork-snapshot)
