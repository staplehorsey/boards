(ns board.object.state.del
  "Deleting board objects: an object is kept with :deleted set to the time of
  deletion. Connectors attached to it go with it. Original:
  board.object.state.del (VM, t2; main.js:444931-444990)."
  (:require [app.transit :as transit]
            [board.object.state.upd :as upd]
            [red.hooks :as hooks]
            [uni.flow :as flow]))

(defn- live-objects [db board-id]
  (remove :deleted (vals (get-in db [:items board-id :woc :items]))))

(defn attached-object-ids
  "Connectors whose ends are attached to object `id`. Original: rJ."
  [db board-id id]
  (for [o (live-objects db board-id)
        :let [{:keys [from-id to-id]} (:data o)]
        :when (or (= id from-id) (= id to-id))]
    (:item-id o)))

(defn- connected? [o id]
  (let [{:keys [from-id to-id]} (:data o)] (or (= id from-id) (= id to-id))))

(defn- children-ids [db board-id id]
  (for [o (live-objects db board-id) :when (= id (get-in o [:data :parent-object-id]))] (:item-id o)))

(defmulti delete-on-connected-object-delete?
  "Whether a connector-like object goes when an object it is attached to
  does; if not, that end comes loose. Original: d_c."
  (fn [o] (get-in o [:data :object-type])))
(defmethod delete-on-connected-object-delete? :default [_] true)
(defmethod delete-on-connected-object-delete? :w-annotation [_] false)

(defn- detach
  "`o` with its ends on object `id` loose. Original: e_c with S5b/U5b."
  [o id]
  (let [end (fn [o id-k rel-k internal-k]
              (if (= id (get-in o [:data id-k])) (update o :data dissoc id-k rel-k internal-k) o))]
    (-> o
        (end :from-id :from-rel :from-internal?)
        (end :to-id :to-rel :to-internal?))))

(defn delete-object
  "Original: VM.
  The children are found by scanning the board, not from the children index
  (aEc), which the original keeps as a cache.
  TODO(port): group membership (f_c)."
  [db {:keys [parent-id item-id]} & {:keys [exclude-ids cascade-delete-children?]}]
  (let [object (get-in db [:items parent-id :woc :items item-id])]
    (if (or (nil? object) (:deleted object))
      db
      (let [deleted (assoc object :deleted (transit/now))
            ;; A mind map node takes its subtree with it.
            cascade-delete-children? (or cascade-delete-children?
                                         (= :mindmap (get-in object [:data :object-type])))
            exclude (conj (or exclude-ids #{}) item-id)
            cascade (cond-> (vec (attached-object-ids db parent-id item-id))
                      cascade-delete-children? (into (children-ids db parent-id item-id)))
            db (upd/update-object db deleted)
            db (reduce (fn [db id]
                         (let [o (get-in db [:items parent-id :woc :items id])]
                           (cond
                             (contains? exclude id) db
                             (and o (connected? o item-id) (not (delete-on-connected-object-delete? o)))
                             (upd/update-object db (detach o item-id))
                             :else (delete-object db {:parent-id parent-id :item-id id} :exclude-ids exclude
                                                  :cascade-delete-children? true))))
                       db cascade)
            ;; Children of a deleted object move up to its parent.
            db (if cascade-delete-children?
                 db
                 (reduce (fn [db id]
                           (if-let [p (get-in object [:data :parent-object-id])]
                             (upd/update-object-f db id assoc-in [:data :parent-object-id] p)
                             (upd/update-object-f db id update :data dissoc :parent-object-id)))
                         db (children-ids db parent-id item-id)))]
        (hooks/apply-hooks db ::on-object-deleted deleted :local? true)))))

(flow/reg-event ::delete-object delete-object)

(defn delete-objects
  "Original: t2."
  [db objects & opts]
  (reduce (fn [db o] (apply delete-object db o opts)) db objects))

(flow/reg-event ::delete-objects delete-objects)
