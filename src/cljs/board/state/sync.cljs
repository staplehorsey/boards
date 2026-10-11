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
      ;; (What booting lays out is written as any local change.)
      (dissoc :sync/write-back :sync/relaid)))

;; ---------------------------------------------------------------------------
;; Objects from the server

(defn- rendered? [object] (some? (or (get-in object [:data :gfx]) (get-in object [:data :rgfx]))))

(defn- connector? [object] (= :connector (get-in object [:data :object-type])))

(defn- try-render [object ctx]
  (try (render/render-object object ctx)
       (catch :default e (js/console.warn "Could not render object" e) object)))

(defn- same-rect? [a b]
  (let [ra (get-in a [:data :rect]) rb (get-in b [:data :rect])]
    (every? #(< (js/Math.abs (- (or (get ra %) 0) (or (get rb %) 0))) 0.5) [:x :y :width :height])))

(defn- close-rect?
  "Whether `a`'s rect and `b`'s differ by less than a pixel: the server's measures
  of an object (agent_text) and the client's agree to that."
  [a b]
  (let [ra (get-in a [:data :rect]) rb (get-in b [:data :rect])]
    (every? #(< (js/Math.abs (- (or (get ra %) 0) (or (get rb %) 0))) 1) [:x :y :width :height])))

(defn- settled-render
  "`object` rendered again and again until its rect stops changing (at most
  `n` times): a shape grows to its text once a render, and a diamond's text
  box grows with it, so one render can leave its text overflowing. Original:
  XTe, which renders a shape's text up to 6 times until its size holds."
  [object ctx n]
  (loop [o (try-render object ctx) n n]
    (let [again (try-render o ctx)]
      (if (or (<= n 0) (same-rect? o again)) again (recur again (dec n))))))

(defn render-unrendered
  "Renders the objects of `board-id` that came without :gfx (written by an
  agent, or by another app), as the client lays out what it makes itself, so
  they are drawn as if made here, without anyone touching them (the
  relayout pass):
  1. the objects other than connectors, each rendered until its size holds
     (`settled-render`: shapes grown to their text);
  2. the hooks: mind maps laid out from their nodes' sizes (board.mindmap.layout);
  3. the connectors routed against the objects as they are now: those that
     came, and the drawn ones attached to an object that moved or grew here;
     twice, the second time cutting their lines around each other's labels.
  What the pass found stale (a rect it changed, and the connectors at it) is
  marked to be written back (:sync/relaid), so the server, and what an agent
  reads back, has the geometry drawn here (by one of the clients that have the
  board open: items.realtime.state); nothing else is written."
  [db board-id]
  (let [objects (vals (get-in db [:items board-id :woc :items]))
        pending (remove #(or (:deleted %) (rendered? %) (not= :object (:item-type %))) objects)]
    (if (empty? pending)
      db
      (let [object-at #(get-in % [:items board-id :woc :items %2])
            {connectors true others false} (group-by connector? pending)
            ctx (placeholder/render-context db board-id)
            db (reduce (fn [db object] (items/upsert-item db (settled-render object ctx 6))) db others)
            ;; Hooks: a mind map an agent wrote is laid out (board.mindmap.layout).
            db (hooks/apply-hooks db ::did-render-unrendered board-id pending)
            moved (set (keep (fn [o] (let [now (object-at db (:item-id o))]
                                       (when (and now (not (same-rect? o now))) (:item-id o))))
                             (remove connector? objects)))
            pending-ids (set (map :item-id pending))
            attached (filter #(and (connector? %) (not (:deleted %)) (rendered? %) (not (pending-ids (:item-id %)))
                                   (or (moved (get-in % [:data :from-id])) (moved (get-in % [:data :to-id]))))
                             objects)
            routed (concat (map :item-id connectors) (map :item-id attached))
            route-all (fn [db]
                        (let [ctx (placeholder/render-context db board-id)]
                          (reduce (fn [db id] (items/upsert-item db (try-render (object-at db id) ctx))) db routed)))
            db (-> db route-all route-all)
            ;; Rendered here from the server's version: the drawn ones that weren't
            ;; in the batch go into the render copy here (the rest go in with it).
            db (reduce (fn [db {:keys [item-id]}] (transient/upsert db (object-at db item-id))) db attached)]
        ;; Written back: only what was stale where it came from, the objects whose rect the
        ;; pass changed (a shape grown to its text) and the connectors at them. An object that
        ;; only lacked its drawing is drawn here and by each client that loads it, without a
        ;; write of its own (a write would be a change in the board's history). Mind maps
        ;; save their layout themselves (board.mindmap.layout).
        (let [stale (set (filter (fn [id] (let [before (some #(when (= id (:item-id %)) %) objects)
                                                now (object-at db id)]
                                            (and (not= :mindmap (get-in now [:data :object-type]))
                                                 (not (close-rect? before now)))))
                                 moved))
              at-stale (fn [c] (or (stale (get-in c [:data :from-id])) (stale (get-in c [:data :to-id]))))]
          (cond-> db
            (seq stale) (update :sync/relaid (fnil into #{})
                                (concat stale (map :item-id (filter at-stale (concat connectors attached)))))))))))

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
