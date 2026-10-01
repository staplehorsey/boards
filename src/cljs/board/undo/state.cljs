(ns board.undo.state
  "Undo and redo of board changes. Object changes are journaled as they
  happen (board.undo.track.state); reg-checkpoint closes the journal into a
  checkpoint {:operation :changes :selected-object-ids}; undo reverts the last
  checkpoint and keeps it for redo. Checkpoints live in the board's woc
  under :checkpoints and :redo-checkpoints (read by board.undo.checkpoint.state).
  Original: board.undo.state (qR, tO, zdd; main.js:448979-449070)."
  (:require [app.transit :as transit]
            [board.object.state.upd :as upd]
            [board.selection.state :as selection]
            [board.undo.track.state :as track]
            [board.viewport.state]
            [items.state.select :as select]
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

(defn reg-checkpoint
  "Closes the pending changes of the selected board into a checkpoint.
  Original: qR.
  TODO(port): merge keys, custom events, editor input checkpoints, syncing."
  [db & {:keys [operation selected-object-ids redo? keep-redo?]}]
  (let [board-id (select/item-id db)
        [changes db] (track/take-changes db board-id)]
    (if (seq changes)
      (let [vk (focused-vk db)
            _ (doseq [f (vals @commit-hooks)] (f db vk))
            checkpoint {:operation operation
                        :changes changes
                        :selected-object-ids (or selected-object-ids (when vk (selection/selected-object-ids db vk)))}]
        (cond-> (update-in db (path board-id redo?) (fnil conj []) checkpoint)
          (and (not redo?) (not keep-redo?)) (assoc-in (path board-id true) [])))
      db)))

(flow/reg-event ::reg-checkpoint reg-checkpoint)

(defn- restore
  "Saves `version` of the changed item, or deletes the item when the change
  created it."
  [db {:keys [parent-id item-id]} version]
  (let [current (get-in db [:items parent-id :woc :items item-id])
        target (or version (when current (assoc current :deleted (transit/now))))]
    (if target
      (upd/update-object db target)
      db)))

(defn undo
  "Reverts the last checkpoint (with :redo? the last undone one) and keeps it
  for the other direction. Original: tO/zdd.
  The selection is cleared, the inverse checkpoint records that (empty)
  selection, and then the checkpoint's own selection is restored (ydd)
  without objects that are still deleted. The original removes an object
  whose creation is undone, where this port marks it deleted; such ids count
  as missing rather than deleted, so they stay selected as in the original.
  TODO(port): :input-undo? (text editor undo) keeps the selection."
  [db & {:keys [redo?]}]
  (let [board-id (select/item-id db)
        stack (get-in db (path board-id redo?))]
    (if-let [{:keys [changes selected-object-ids] :as checkpoint} (peek stack)]
      (let [db (binding [track/*tracking?* false]
                 (reduce (fn [db c] (restore db c (:revert c))) db (rseq changes)))
            vk (focused-vk db)
            db (cond-> db vk (selection/unselect-objects vk))
            inverse (assoc checkpoint
                           :changes (mapv (fn [c] (assoc c :apply (:revert c) :revert (:apply c))) changes)
                           :selected-object-ids (when vk (selection/selected-object-ids db vk)))
            removed (set (keep #(when (nil? (:revert %)) (:item-id %)) changes))
            deleted? #(and (not (removed %)) (get-in db [:items board-id :woc :items % :deleted]))]
        (cond-> (-> (assoc-in db (path board-id redo?) (pop stack))
                    (update-in (path board-id (not redo?)) (fnil conj []) inverse))
          vk (selection/set-selected-object-ids vk (remove deleted? selected-object-ids))))
      db)))

(flow/reg-event ::undo undo)
(flow/reg-event ::redo (fn [db & _] (undo db :redo? true)))
