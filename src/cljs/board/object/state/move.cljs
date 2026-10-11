(ns board.object.state.move
  "Moving objects with the pointer: will-move-objects snapshots the objects,
  move-moving-objects places them at a pointer position (snapped), finish-move-objects
  saves them, rollback restores them. While moving, only the render copy
  changes. Original: board.object.state.move (C9e, a5c, B9e; main.js:215640,
  446795-446900)."
  (:require [board.object.model :refer [locked?]]
            [board.multiplayer.state :as mp]
            [board.connector.model :as connector]
            [board.group.state :as group]
            [board.guides.model]
            [board.guides.state.snap :as snap]
            [board.object.model.move :as model]
            [board.object.state.moving :as moving]
            [board.object.state.transient :as transient]
            [board.object.state.upd :as upd]
            [board.viewport.state]
            [geom.rect :as rect]
            [red.hooks :as hooks]
            [theme.state]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defn- moving [db] (moving/fast-move db))

(defn- render-object [db file-id id]
  (or (get-in db [::transient/objects file-id id])
      (get-in db [:items file-id :woc :items id])))

(defn- connector? [o] (and (= :connector (get-in o [:data :object-type])) (not (:deleted o))))

(defn- ends-moving?
  "Whether both ends of connector `o` are attached to moving objects `ids`."
  [o ids]
  (let [{:keys [from-id to-id]} (:data o)]
    (and from-id to-id (contains? ids from-id) (contains? ids to-id))))

(defn carried-connectors
  "Connectors not moving themselves whose both ends move: they move along.
  Original: c5c's :extra-moving-ids."
  [db file-id ids]
  (for [o (vals (get-in db [:items file-id :woc :items]))
        :when (and (connector? o) (not (contains? ids (:item-id o))) (ends-moving? o ids))]
    o))


(defn descendant-ids
  "Ids of the live objects nested (at any depth) in objects `ids`, not
  counting `ids` themselves."
  [db file-id ids]
  (group/descendant-ids (get-in db [:items file-id :woc :items]) ids))

(defn sync-parents
  "Puts each of objects `ids` in the object it now lies in. Original: hHc."
  [db file-id ids & opts]
  (reduce upd/update-object db (apply group/reparented (get-in db [:items file-id :woc :items]) ids opts)))

(declare with-attached-connectors)

(defn will-move-objects
  "Starts moving objects `ids` of the viewport's board, grabbed at board
  point `start-pos` (the bounds' corner when nil).
  Children of moving objects (a group's) move with them, and so do
  connectors between moving objects (c5c).
  With `broadcast?` (a move by the pointer), collaborators are told which
  objects move, and then how far (MWc, OWc, PWc); a keyboard nudge isn't
  shared, the others see it with the items (and ease it there,
  board.multiplayer.moves): shared, its start and its one step came a frame
  apart, and were drawn as a jump.
  Many objects (over 100) move as sprites only, a fast move (f5c)."
  [db {:keys [file-id]} ids & {:keys [start-pos broadcast?]}]
  (let [top (into {} (for [id ids
                           :let [o (render-object db file-id id)]
                           :when (and o (not (locked? o)))]
                       [id o]))
        objects (into top (for [id (descendant-ids db file-id (keys top))
                                :let [o (render-object db file-id id)]
                                :when o]
                            [id o]))
        objects (into objects (for [o (carried-connectors db file-id (set (keys objects)))]
                                [(:item-id o) (render-object db file-id (:item-id o))]))]
    (if (empty? objects)
      db
      (let [bounds (rect/bounding-rect (map model/snapping-rect (vals top)))
            with-pointer? (some? start-pos)
            start-pos (or start-pos (select-keys bounds [:x :y]))
            ;; Each moving object's type may keep its own state in the move
            ;; (OXc, through QXc).
            [m db] (moving/apply-to-moving {:file-id file-id
                                            :all-ids (set (keys objects))
                                            :selected-ids (set (keys top))
                                            :direct-ids (set (keys top))
                                            :with-pointer? with-pointer?
                                            :broadcast? (boolean broadcast?)
                                            :fast? (> (count objects) moving/fast-move-threshold)
                                            :start-objects objects
                                            :start-bounds bounds
                                            :start-pos start-pos
                                            :pos-offset {:x (- (:x bounds) (:x start-pos)) :y (- (:y bounds) (:y start-pos))}
                                            :delta {:x 0 :y 0}}
                                           db moving/on-movement-started)]
        (cond-> (moving/set-fast-move db (with-attached-connectors db m))
          broadcast? (mp/move-start! (keys top) start-pos))))))

(flow/reg-event ::will-move-objects will-move-objects)

(defn attached-connectors
  "The connectors to re-route for moving objects `ids`: those attached to
  one, unless both their ends move (they move along), and moving ones with
  an end on an object that stays. Original: c5c's :connected-ids."
  [db file-id ids]
  (for [[_ o] (get-in db [::transient/objects file-id])
        :when (connector? o)
        :let [{:keys [from-id to-id]} (:data o)]
        :when (if (contains? ids (:item-id o))
                (or (and from-id (not (contains? ids from-id))) (and to-id (not (contains? ids to-id))))
                (and (some #(connector/attached? o %) ids) (not (ends-moving? o ids))))]
    o))

(defn reroute-connectors
  "Re-routes the connectors attached to moved objects; `save` stores each.
  `connector-ids`, when given, are those connectors (a move finds them once,
  as it starts, not on every pointer move)."
  ([db file-id ids save] (reroute-connectors db file-id ids save nil))
  ([db file-id ids save connector-ids]
   (let [connectors (if connector-ids
                      (keep #(let [c (get-in db [::transient/objects file-id %])] (when (connector? c) c)) connector-ids)
                      (attached-connectors db file-id ids))]
     (if (empty? connectors)
       db
       (let [theme (flow/sub db :theme.state/theme file-id)
             lookup #(get-in db [::transient/objects file-id %])]
         (reduce (fn [db c] (save db (connector/reroute c lookup theme (connector/items-siblings (get-in db [::transient/objects file-id])))))
                 db connectors))))))

(defn with-attached-connectors
  "Move `m` knowing the connectors its moving objects re-route (see
  attached-connectors), which don't change while it runs."
  [db {:keys [file-id all-ids] :as m}]
  (assoc m :attached-ids (mapv :item-id (attached-connectors db file-id all-ids))))

(defn- place
  "Draws the moving objects moved, each by its type's delta (rYc). A fast
  move (many objects) leaves the render copies alone: the sprites move."
  [db {:keys [file-id start-objects all-ids fast? attached-ids] :as m}]
  (if fast?
    db
    (-> (reduce-kv (fn [db _ o]
                     (transient/upsert db (moving/moving-object o m)))
                   db start-objects)
        (reroute-connectors file-id all-ids transient/upsert attached-ids))))

(defn move-moving-objects
  "Moves the objects so the grab point follows board point `pos`, or by
  `delta` from where they started. Original: a5c."
  [db {vk :viewport-key :keys [pos delta snap? axis-lock]}]
  (if-let [{:keys [start-bounds pos-offset all-ids] :as m} (moving db)]
    (let [moved (if delta
                  (merge start-bounds {:x (+ (:x start-bounds) (:x delta 0)) :y (+ (:y start-bounds) (:y delta 0))})
                  (merge start-bounds {:x (+ (:x pos) (:x pos-offset)) :y (+ (:y pos) (:y pos-offset))}))
          snapped (if snap? (snap/snap-rect db vk moved) moved)
          snapped (case axis-lock
                    :x (assoc snapped :x (:x moved))
                    :y (assoc snapped :y (:y moved))
                    snapped)
          delta {:x (- (:x snapped) (:x start-bounds)) :y (- (:y snapped) (:y start-bounds))}
          [m db] (moving/apply-to-moving (assoc m :delta delta) db moving/on-movement-updated)]
      (cond-> (-> (place db m) (moving/set-fast-move m))
        (:broadcast? m) (mp/move-update! delta)))
    db))

(flow/reg-event ::move-moving-objects move-moving-objects)

(defmulti move-object
  "Saves moving `object` (as it started) moved by `delta` at the end of
  move `m`. Original: move-object (E4c, C4c)."
  (fn [_db object _delta _m] (get-in object [:data :object-type])))

(defmethod move-object :default [db object delta _m]
  (upd/update-object db (model/translate-object object delta)))

(defmulti did-move-object
  "What a moved object's type does once the move is saved, with the move
  `m`. Original: did-move-object (QQm)."
  (fn [_db object _m] (get-in object [:data :object-type])))

(defmethod did-move-object :default [db _ _] db)

(defn- did-move-objects
  "Each directly moved object's type acts on it, in the board's order (B9e
  goes through them as K7b orders them)."
  [db {:keys [file-id direct-ids] :as m}]
  (let [items (get-in db [:items file-id :woc :items])]
    (reduce (fn [db id]
              (if-let [o (get-in db [:items file-id :woc :items id])]
                (did-move-object db o m)
                db))
            db (sort-by #(some->> (get items %) (group/absolute-order items)) vindex/compare-keys direct-ids))))

(defn- finish-move-objects*
  "Saves the moved objects; see finish-move-objects."
  [db vk pointer-pos]
  (if-let [{:keys [file-id start-objects delta all-ids selected-ids] :as m} (moving db)]
    (let [db (moving/clear-fast-move db)]
      (if (= delta {:x 0 :y 0})
        db
        (-> (reduce-kv (fn [db _ o]
                         ;; The object as it is saved now: a change that arrived during the
                         ;; move (a remote edit) is kept, not written over by the copy
                         ;; taken when the move began.
                         (let [db (move-object db (or (get-in db [:items file-id :woc :items (:item-id o)]) o) delta m)
                               moved (get-in db [:items file-id :woc :items (:item-id o)])]
                           (hooks/apply-hooks db ::on-object-moved-hook moved delta vk)))
                       db start-objects)
            (sync-parents file-id all-ids :direct-ids selected-ids :pointer-pos pointer-pos)
            (reroute-connectors file-id all-ids upd/update-object)
            ;; Moved connectors re-route from their moved ends and waypoints.
            (as-> db (let [theme (flow/sub db :theme.state/theme file-id)
                           lookup #(get-in db [:items file-id :woc :items %])]
                       (reduce (fn [db id]
                                 (let [c (lookup id)]
                                   (if (connector? c) (upd/update-object db (connector/reroute c lookup theme (connector/items-siblings (get-in db [:items file-id :woc :items])))) db)))
                               db (keys start-objects))))
            (did-move-objects m))))
    db))

(defn finish-move-objects
  "Saves the moved objects, each as its type moves it (E4c); they join the
  objects they now lie in (the pointer, at `pointer-pos`, picks the frame);
  then the directly moved ones' types act on them (QQm).
  Collaborators are told a shared move ended (PWc)."
  [db vk & {:keys [pointer-pos]}]
  (let [broadcast? (:broadcast? (moving db))]
    (cond-> (finish-move-objects* db vk pointer-pos)
      broadcast? mp/move-end!)))

(flow/reg-event ::finish-move-objects finish-move-objects)

(defn translate-objects
  "Moves each object of `deltas` ({id {:x dx :y dy}}) with its descendants,
  saving them, and re-routes the connectors attached. Original: FN for each."
  [db file-id deltas]
  (let [moves (into {} (mapcat (fn [[id d]] (map vector (cons id (descendant-ids db file-id [id])) (repeat d)))
                               deltas))
        db (reduce-kv (fn [db id d]
                        (if-let [o (get-in db [:items file-id :woc :items id])]
                          (upd/update-object db (model/translate-object o d))
                          db))
                      db moves)
        theme (flow/sub db :theme.state/theme file-id)
        lookup #(get-in db [:items file-id :woc :items %])
        ids (set (keys moves))
        db (sync-parents db file-id ids :adopt-only? true)]
    (reduce (fn [db [_ c]]
              (if (and (= :connector (get-in c [:data :object-type])) (not (:deleted c))
                       (not (contains? ids (:item-id c)))
                       (some #(connector/attached? c %) ids))
                (upd/update-object db (connector/reroute c lookup theme (connector/items-siblings (get-in db [:items file-id :woc :items]))))
                db))
            db (get-in db [:items file-id :woc :items]))))

(defn rollback
  "Puts the objects back where they started; types that showed the move
  elsewhere (a stack's slots) undo that through ::did-rollback-hook."
  [db]
  (if-let [m (moving db)]
    (-> (place db (assoc m :delta {:x 0 :y 0}))
        moving/clear-fast-move
        (as-> db (hooks/apply-hooks db ::did-rollback-hook m)))
    db))

(flow/reg-event ::rollback rollback)
