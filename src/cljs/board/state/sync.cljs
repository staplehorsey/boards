(ns board.state.sync
  "Bringing synced objects into a board. Original: the
  :board.state.sync/did-sync-board-items post-process hook (main.js:445107)."
  (:require [board.object.render :as render]
            [board.object.state.transient :as transient]
            [board.placeholder.state :as placeholder]
            [items.state :as items]
            [red.hooks :as hooks]
            [uni.core.vindex :as vindex]))

(defn- object-index-path [board-id] [:items board-id :woc :object-index])

(defn- index-object [db board-id {:keys [item-id] :as object}]
  (let [order (get-in object [:data :order])]
    (update-in db (object-index-path board-id)
               (fn [index]
                 (let [index (or index (vindex/empty-index))]
                   (if (and (vector? order) (contains? #{nil item-id} (vindex/id-at index order)))
                     (vindex/assoc-id index item-id order)
                     index))))))

(defn did-sync-board-items
  "Upserts each synced object into the render copy and the z-order index; a
  deleted one leaves both.
  The original's hook also keeps the children index (aEc, a cache: children are
  found by scanning here) and applies the local changes and rollbacks of its own
  sync engine (items.realtime.state keeps the pending, in-flight and
  rejected objects here).
  TODO(port): items.model.upgrade (the version-gated migrations of objects
  older than v91, t_c's :object method) and the did-update-object methods
  (EQm: a sticky's open editor taking the remote text, a mind map's
  needs-relayout? flag)."
  [db board-id objects]
  (let [db (update-in db (object-index-path board-id) #(or % (vindex/empty-index)))]
    (reduce (fn [db object]
              (if (:deleted object)
                (-> db (transient/remove-object object)
                    (update-in (object-index-path board-id)
                               (fn [index] (if (and index (vindex/key-of index (:item-id object)))
                                             (vindex/dissoc-id index (:item-id object))
                                             index))))
                (-> db (transient/upsert object) (index-object board-id object))))
            db objects)))

(defn sync-board!
  "Syncs every object child of `board-id` already in the db (e.g. at boot)."
  [db board-id]
  (did-sync-board-items db board-id
                        (filter #(= :object (:item-type %)) (vals (get-in db [:items board-id :woc :items])))))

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
    (reduce (fn [db {:keys [item-id]}]
              (let [object (items/get-item db item-id)]
                (if (:deleted object)
                  (transient/remove-object db object)
                  (-> db (transient/upsert object) (index-object board-id object)))))
            db objects)))
