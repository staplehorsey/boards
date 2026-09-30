(ns board.state.sync
  "Bringing synced objects into a board. Original: the
  :board.state.sync/did-sync-board-items post-process hook (main.js:445107)."
  (:require [board.object.state.transient :as transient]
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
  "Upserts each synced object into the render copy and the z-order index.
  TODO(port): the original also maintains the children index (aEc), handles
  deletions, local changes and rollbacks, upgrades, and remote-change hooks."
  [db board-id objects]
  (let [db (update-in db (object-index-path board-id) #(or % (vindex/empty-index)))]
    (reduce (fn [db object]
              (if (:deleted object)
                db
                (-> db (transient/upsert object) (index-object board-id object))))
            db objects)))

(defn sync-board!
  "Syncs every object child of `board-id` already in the db (e.g. at boot)."
  [db board-id]
  (did-sync-board-items db board-id
                        (filter #(= :object (:item-type %)) (vals (get-in db [:items board-id :woc :items])))))

