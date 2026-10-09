(ns board.state.sync
  "Bringing synced objects into a board. Original: the
  :board.state.sync/did-sync-board-items post-process hook (main.js:445107)."
  (:require [app.transit :as transit]
            [board.mindmap.layout :as mindmap-layout]
            [board.object.state.del :as del]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.object.state.transient :as transient]
            [board.placeholder.state :as placeholder]
            [items.state :as items]
            [red.hooks :as hooks]
            [uni.core.vindex :as vindex]))

(defn- object-index-path [board-id] [:items board-id :woc :object-index])

(defn- index-object
  "Puts `object` in the board's z-order index at its :order; when another
  object holds that key (two people took it at once), just after or before
  it (`vindex/free-key`, the original's uOb), saved with its new key and
  marked to be written back (:sync/write-back). Never leaves an object out."
  [db board-id {:keys [item-id] :as object}]
  (let [order (get-in object [:data :order])
        index (or (get-in db (object-index-path board-id)) (vindex/empty-index))]
    (if-not (vector? order)
      db
      (let [k (vindex/free-key index item-id order)
            db (assoc-in db (object-index-path board-id) (vindex/assoc-id index item-id k))]
        (if (= k order)
          db
          (let [moved (assoc-in (or (items/get-item db item-id) object) [:data :order] k)]
            (-> db
                (items/upsert-item moved)
                (transient/upsert moved)
                (update :sync/write-back (fnil conj #{}) item-id))))))))

(defmulti did-update-object
  "The board after `object` was brought in from a sync. Original: EQm
  (board.state.sync/did-update-object)."
  (fn [_db _board-id object] (get-in object [:data :object-type])))
(defmethod did-update-object :default [db _ _] db)

(defmethod did-update-object :mindmap [db board-id object]
  ;; Original: the :mindmap method: needs-relayout? is cleared and the map laid out (Rnf).
  (let [current (get-in db [:items board-id :woc :items (:item-id object)])]
    (if (get-in current [:data :needs-relayout?])
      (let [db (upd/update-object db (update current :data dissoc :needs-relayout?))]
        (mindmap-layout/relayout db board-id (get-in db [:items board-id :woc :items (:item-id object)])))
      db)))

(defn did-sync-board-items
  "Upserts each synced object into the render copy and the z-order index; a
  deleted one leaves both.
  The original's hook also keeps the children index (aEc, a cache: children are
  found by scanning here) and applies the local changes and rollbacks of its own
  sync engine (items.realtime.state keeps the pending, in-flight and
  rejected objects here).
  After the upserts each object's did-update-object method runs (EQm): a mind map
  marked needs-relayout? (an agent writes its nodes with a first guess of
  their places) is laid out and the mark cleared. A sticky's open editor takes
  the remote text because the editor reads it from the object (checked by
  tests/server/remote-edit-in-editor.mjs)."
  [db board-id objects]
  (let [db (update-in db (object-index-path board-id) #(or % (vindex/empty-index)))
        db (reduce (fn [db object]
              (if (:deleted object)
                (-> db (transient/remove-object object)
                    (update-in (object-index-path board-id)
                               (fn [index] (if (and index (vindex/key-of index (:item-id object)))
                                             (vindex/dissoc-id index (:item-id object))
                                             index))))
                (-> db (transient/upsert object) (index-object board-id object))))
                   db objects)]
    ;; Once the whole batch is in, each object's own did-update-object.
    (reduce (fn [db object] (if (:deleted object) db (did-update-object db board-id object)))
            db objects)))

(defn sync-board!
  "Syncs every object child of `board-id` already in the db (e.g. at boot)."
  [db board-id]
  ;; (What a collision moves is written as any local change: the store differs
  ;; from what the server sent.)
  (-> (did-sync-board-items db board-id
                            (filter #(= :object (:item-type %)) (vals (get-in db [:items board-id :woc :items]))))
      (dissoc :sync/write-back)))

;; ---------------------------------------------------------------------------
;; Objects from the server

(defn- rendered? [object] (some? (or (get-in object [:data :gfx]) (get-in object [:data :rgfx]))))

(defn render-unrendered
  "Renders the objects of `board-id` that came without :gfx (e.g. written by
  an agent), so the canvas can draw them."
  [db board-id]
  (let [pending (remove #(or (:deleted %) (rendered? %) (not= :object (:item-type %)))
                        (vals (get-in db [:items board-id :woc :items])))]
    (if (empty? pending)
      db
      (let [ctx (placeholder/render-context db board-id)]
        (-> (reduce (fn [db object]
                      (let [object (try (render/render-object object ctx)
                                        (catch :default e (js/console.warn "Could not render object" e) object))]
                        (items/upsert-item db object)))
                    db pending)
            ;; Hooks: a mind map an agent wrote is laid out (board.mindmap.layout).
            (as-> db (hooks/apply-hooks db ::did-render-unrendered board-id pending)))))))

(defn tables-of
  "The board tables (:fresh-table objects) that the table items `items`
  (heads and rows) belong to."
  [db items]
  (let [heads (set (keep (fn [{:keys [item-type item-id data]}]
                           (if (= :tb-head item-type) item-id (:head-id data)))
                         items))]
    (when (seq heads)
      (->> (set (map :parent-id items))
           (mapcat #(vals (get-in db [:items % :woc :items])))
           (filter #(and (= :fresh-table (get-in % [:data :object-type])) (not (:deleted %))
                         (contains? heads (get-in % [:data :head-id]))))))))

(defn redraw-table
  "Board table `table` drawn again from its items, as they are now."
  [db table]
  (let [object (try (render/render-object (items/get-item db (:item-id table)) (placeholder/render-context db (:parent-id table)))
                    (catch :default e (js/console.warn "Could not render table" e) nil))]
    (if object
      (-> (items/upsert-item db object) (transient/upsert object))
      db)))

(defn- loose-ends
  "Connectors (and the like) of board `board-id` attached to an object that
  is deleted (someone attached or edited one while someone else deleted the
  object): gone as a local delete takes them, or with that end loose (an
  annotation), marked to be written back. Original: what VM does to the
  objects attached to a deleted one (rJ, d_c, e_c)."
  [db board-id]
  (let [objects (get-in db [:items board-id :woc :items])
        gone? (fn [id] (some-> (get objects id) :deleted))]
    (reduce (fn [db o]
              (let [{:keys [from-id to-id]} (:data o)
                    dead (filter #(and % (gone? %)) [from-id to-id])]
                (if (or (:deleted o) (empty? dead))
                  db
                  (let [fixed (if (del/delete-on-connected-object-delete? o)
                                (assoc o :deleted (transit/now))
                                (reduce del/detach o dead))]
                    (-> db
                        (items/upsert-item fixed)
                        (cond-> (:deleted fixed) (-> (transient/remove-object fixed)
                                                     (update-in (object-index-path board-id) #(some-> % (vindex/dissoc-id (:item-id fixed))))))
                        (cond-> (not (:deleted fixed)) (transient/upsert fixed))
                        (update :sync/write-back (fnil conj #{}) (:item-id fixed)))))))
            db (filter #(or (get-in % [:data :from-id]) (get-in % [:data :to-id])) (vals objects)))))

(defn apply-remote-objects
  "Objects of `board-id` changed by someone else: stored, rendered when they
  came without :gfx, and put into (or taken out of) the render copy and the
  z-order index."
  [db board-id objects]
  (let [db (reduce (fn [db object]
                     (-> (items/upsert-item db object)
                         (update-in (object-index-path board-id)
                                    #(vindex/dissoc-id (or % (vindex/empty-index)) (:item-id object)))))
                   db objects)
        db (render-unrendered db board-id)]
    (-> (reduce (fn [db {:keys [item-id]}]
                  (let [object (items/get-item db item-id)]
                    (if (:deleted object)
                      (transient/remove-object db object)
                      (-> db (transient/upsert object) (index-object board-id object)))))
                db objects)
        (loose-ends board-id))))
