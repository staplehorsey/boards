(ns board.undo.state
  "Undo and redo of board changes. Object changes are journaled as they
  happen (board.undo.track.state); reg-checkpoint closes the journal into a
  checkpoint {:operation :changes :selected-object-ids}; undo reverts the last
  checkpoint and keeps it for redo. Checkpoints live in the board's woc
  under :checkpoints and :redo-checkpoints (read by board.undo.checkpoint.state).
  Original: board.undo.state (qR, tO, zdd; main.js:448979-449070)."
  (:require [app.transit :as transit]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.state :as selection]
            [board.undo.track.state :as track]
            [board.viewport.state]
            [items.state.select :as select]
            [items.sync.diff :as diff]
            [items.sync.state :as sync]
            [uni.flow :as flow]))

(defn- path [board-id redo?] [:items board-id :woc (if redo? :redo-checkpoints :checkpoints)])

(defn- focused-vk
  "The viewport of the selected board. Original: nK (focused-pane-viewport-key)."
  [db]
  (flow/sub db :board.viewport.state/focused-pane-viewport-key))

(defonce ^{:doc "Functions (fn [db vk]) run when changes are committed, keyed by
  who registered them. The original's qR also builds the single selected
  object's editor context (board.editor.state, which requires this
  namespace, registers it here)."}
  commit-hooks (atom {}))

(defonce ^{:doc "Functions (fn [db board-id]) run when a checkpoint is registered, keyed by who
  registered them. The original's qR also gives the open text editor a checkpoint of its own whose
  undo is the board's (ERm with :input-undo?); board.editor.state registers that here."}
  checkpoint-hooks (atom {}))

(def ^:private max-checkpoints
  "How many checkpoints each stack keeps; the oldest goes. Original: XKc."
  32)

(defn- push-checkpoint
  "Adds `checkpoint` to `stack`, merged into the last one when both have the
  same :merge-key. Original: UVc."
  [stack {:keys [merge-key] :as checkpoint}]
  (let [stack (or stack [])
        last-cp (peek stack)]
    (if (and merge-key (= merge-key (:merge-key last-cp)))
      (conj (pop stack) (update last-cp :changes into (:changes checkpoint)))
      (let [stack (conj stack checkpoint)]
        (if (> (count stack) max-checkpoints) (subvec stack 1) stack)))))

(defn reg-checkpoint
  "Closes the pending changes of the selected board into a checkpoint. A
  checkpoint with the :merge-key of the last one joins it. Its
  :custom-events ([event & args]) run when it is undone or redone.
  Original: qR. A checkpoint with a :merge-key syncs the board right away
  (:items.sync.state/sync-items), and while a text editor is open it gets a
  checkpoint of its own, undone with the board's (:input-undo?)."
  [db & {:keys [operation selected-object-ids redo? keep-redo? merge-key custom-events]}]
  (let [board-id (select/item-id db)
        [changes db] (track/take-changes db board-id)]
    (if (seq changes)
      (let [vk (focused-vk db)
            _ (doseq [f (vals @commit-hooks)] (f db vk))
            checkpoint (cond-> {:operation operation
                                :changes changes
                                :selected-object-ids (or selected-object-ids (when vk (selection/selected-object-ids db vk)))}
                         custom-events (assoc :custom-events custom-events)
                         merge-key (assoc :merge-key merge-key))]
        (as-> db db
          (if merge-key (sync/sync-items db {:item-id board-id :only-if-dirty? true :instant-sync? true}) db)
          (reduce (fn [db f] (f db board-id redo?)) db (vals @checkpoint-hooks))
          (cond-> (update-in db (path board-id redo?) push-checkpoint checkpoint)
            (and (not redo?) (not keep-redo?)) (assoc-in (path board-id true) []))))
      db)))

(flow/reg-event ::reg-checkpoint reg-checkpoint)

(def ^:private derived-keys
  "What an object's data holds that is made from the rest (its drawing), not changed on its own."
  #{:gfx :rgfx :overlay-gfx :hitboxes :ref-item-deps})

(defn- undo-by-diff
  "`version` (the item as it was before a change that made it `after`) put back on `current` by what
  the change did, not whole: the data's keys that the change set are back as they were and those it
  did not touch stay as they are now, so what others did to them meanwhile is not undone. The object
  is drawn again from its data."
  [db current after version]
  (let [strip #(apply dissoc % derived-keys)
        data (diff/apply-diff (strip (:data current)) (diff/diff (strip (:data after)) (strip (:data version))))
        object (assoc version :data (merge data (select-keys (:data current) derived-keys)))]
    (try (render/render-object object (placeholder/render-context db (:parent-id current)))
         (catch :default _ object))))

(defn- restore
  "Saves `version` of the changed item, or deletes the item when the change
  created it. An object changed since (by someone else, say) takes back only what
  the change set."
  [db {:keys [parent-id item-id apply]} version]
  (let [current (get-in db [:items parent-id :woc :items item-id])
        by-diff? (and version current apply (not (:deleted current)) (not (:deleted version))
                      (= :object (:item-type current)) (map? (:data version)) (map? (:data apply)))
        target (cond by-diff? (undo-by-diff db current apply version)
                     :else (or version (when current (assoc current :deleted (transit/now)))))]
    (if target
      (upd/update-object db target)
      db)))

(defn rollback-pending
  "Reverts the changes not yet in a checkpoint, as if they never happened
  (for a cancelled drag). Original: QVd with ZUd."
  [db]
  (let [board-id (select/item-id db)
        [changes db] (track/take-changes db board-id)]
    (binding [track/*tracking?* false]
      (reduce (fn [db c] (restore db c (:revert c))) db (rseq changes)))))

(defn undo
  "Reverts the last checkpoint (with :redo? the last undone one) and keeps it
  for the other direction. Original: tO/zdd.
  The selection is cleared, the inverse checkpoint records that (empty)
  selection, and then the checkpoint's own selection is restored (ydd)
  without objects that are still deleted. Undoing a creation leaves the item
  in the document marked deleted in the original too (the reference's
  document shows it); the selection treats such ids as missing rather than
  deleted, so they stay selected as in the original.
  With :input-undo? (the text editor's undo reaching a board change) the
  selection is kept as it is."
  [db & {:keys [redo? input-undo?]}]
  (let [;; Changes not yet in a checkpoint become one first.
        db (reg-checkpoint db :operation :undo/unsquashed-changes!)
        board-id (select/item-id db)
        stack (get-in db (path board-id redo?))]
    (if-let [{:keys [changes selected-object-ids custom-events] :as checkpoint} (peek stack)]
      (let [db (binding [track/*tracking?* false]
                 (reduce (fn [db c] (restore db c (:revert c))) db (rseq changes)))
            db (reduce (fn [db [event & args]] (apply flow/apply-event db event args)) db custom-events)
            vk (when-not input-undo? (focused-vk db))
            db (cond-> db vk (selection/unselect-objects vk))
            inverse (assoc checkpoint
                           :changes (mapv (fn [c] (assoc c :apply (:revert c) :revert (:apply c))) changes)
                           :selected-object-ids (when vk (selection/selected-object-ids db vk)))
            removed (set (keep #(when (nil? (:revert %)) (:item-id %)) changes))
            deleted? #(and (not (removed %)) (get-in db [:items board-id :woc :items % :deleted]))]
        (cond-> (-> (assoc-in db (path board-id redo?) (pop stack))
                    (update-in (path board-id (not redo?)) push-checkpoint (dissoc inverse :merge-key)))
          vk (selection/set-selected-object-ids vk (remove deleted? selected-object-ids))))
      db)))

(flow/reg-event ::undo undo)
(flow/reg-event ::redo (fn [db & _] (undo db :redo? true)))
