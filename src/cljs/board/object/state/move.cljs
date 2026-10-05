(ns board.object.state.move
  "Moving objects with the pointer: will-move-objects snapshots the objects,
  move-moving-objects places them at a pointer position (snapped), finish-move-objects
  saves them, rollback restores them. While moving, only the render copy
  changes. Original: board.object.state.move (C9e, a5c, B9e; main.js:215640,
  446795-446900)."
  (:require [board.connector.model :as connector]
            [board.group.state :as group]
            [board.grid.state :as grid]
            [board.guides.model :as guides]
            [board.object.model.move :as model]
            [board.object.state.transient :as transient]
            [board.object.state.upd :as upd]
            [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [red.hooks :as hooks]
            [theme.state]
            [uni.flow :as flow]))

(defn- moving [db] (::moving db))

(flow/reg-sub ::moving ::moving)
(flow/reg-sub ::moving-objects? (fn [m _] (boolean (seq (:all-ids m)))) [::moving])
(flow/reg-sub ::moving-object-ids (fn [m _] (:all-ids m)) [::moving])

(defn- render-object [db file-id id]
  (or (get-in db [::transient/objects file-id id])
      (get-in db [:items file-id :woc :items id])))

(defn- locked? [object] (boolean (get-in object [:data :locked])))

(defn- connector? [o] (and (= :connector (get-in o [:data :object-type])) (not (:deleted o))))

(defn- ends-moving?
  "Whether both ends of connector `o` are attached to moving objects `ids`."
  [o ids]
  (let [{:keys [from-id to-id]} (:data o)]
    (and from-id to-id (contains? ids from-id) (contains? ids to-id))))

(defn- carried-connectors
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
  (let [by-parent (group-by #(get-in % [:data :parent-object-id])
                            (remove :deleted (vals (get-in db [:items file-id :woc :items]))))]
    (loop [todo (vec ids) seen (set ids) out []]
      (if-let [id (peek todo)]
        (let [kids (remove (comp seen :item-id) (get by-parent id))]
          (recur (into (pop todo) (map :item-id kids)) (into seen (map :item-id kids)) (into out (map :item-id kids))))
        out))))

(defn sync-parents
  "Puts each of objects `ids` in the object it now lies in. Original: hHc."
  [db file-id ids & opts]
  (reduce upd/update-object db (apply group/reparented (get-in db [:items file-id :woc :items]) ids opts)))

(defn will-move-objects
  "Starts moving objects `ids` of the viewport's board, grabbed at board
  point `start-pos` (the bounds' corner when nil).
  Children of moving objects (a group's) move with them, and so do
  connectors between moving objects (c5c).
  TODO(port): fast/slow movement sprites (f5c), broadcasting."
  [db {:keys [file-id]} ids & {:keys [start-pos]}]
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
      (let [bounds (rect/bounding-rect (map #(get-in % [:data :rect]) (vals top)))
            start-pos (or start-pos (select-keys bounds [:x :y]))]
        (assoc db ::moving {:file-id file-id
                            :all-ids (set (keys objects))
                            :start-objects objects
                            :start-bounds bounds
                            :start-pos start-pos
                            :pos-offset {:x (- (:x bounds) (:x start-pos)) :y (- (:y bounds) (:y start-pos))}
                            :delta {:x 0 :y 0}})))))

(flow/reg-event ::will-move-objects will-move-objects)

(defn- snap-points
  "Edges and centers of the other objects in view. Original: j3c."
  [db {:keys [file-id] :as vk} exclude]
  (let [visible (flow/sub db ::viewport/visible-canvas-rect vk)]
    (for [[id o] (get-in db [::transient/objects file-id])
          :let [r (get-in o [:data :rect])]
          :when (and (not (exclude id)) (not (:deleted o)) (rect/rect? r)
                     (or (nil? visible) (rect/intersects? r visible)))
          p (guides/object-snap-points r)]
      p)))

(defn- attached-connectors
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

(defn- reroute-connectors
  "Re-routes the connectors attached to moved objects; `save` stores each."
  [db file-id ids save]
  (let [theme (flow/sub db :theme.state/theme file-id)
        lookup #(get-in db [::transient/objects file-id %])]
    (reduce (fn [db c] (save db (connector/reroute c lookup theme)))
            db (attached-connectors db file-id ids))))

(defn- place [db {:keys [file-id start-objects all-ids]} delta]
  (-> (reduce-kv (fn [db _ o] (transient/upsert db (model/translate-object o delta)))
                 db start-objects)
      (reroute-connectors file-id all-ids transient/upsert)))

(defn move-moving-objects
  "Moves the objects so the grab point follows board point `pos`, or by
  `delta` from where they started. Original: a5c."
  [db {vk :viewport-key :keys [pos delta snap? axis-lock]}]
  (if-let [{:keys [start-bounds pos-offset all-ids] :as m} (moving db)]
    (let [moved (if delta
                  (merge start-bounds {:x (+ (:x start-bounds) (:x delta 0)) :y (+ (:y start-bounds) (:y delta 0))})
                  (merge start-bounds {:x (+ (:x pos) (:x pos-offset)) :y (+ (:y pos) (:y pos-offset))}))
          zoom (flow/sub db ::viewport/zoom vk)
          grid-size (flow/sub db ::grid/grid-size vk)
          snapped (if snap?
                    (guides/snap-rect moved (max (* guides/snap-distance zoom) (/ grid-size 2))
                                      (snap-points db vk all-ids) grid-size)
                    moved)
          snapped (case axis-lock
                    :x (assoc snapped :x (:x moved))
                    :y (assoc snapped :y (:y moved))
                    snapped)
          delta {:x (- (:x snapped) (:x start-bounds)) :y (- (:y snapped) (:y start-bounds))}]
      (-> (place db m delta)
          (assoc-in [::moving :delta] delta)))
    db))

(flow/reg-event ::move-moving-objects move-moving-objects)

(defn finish-move-objects
  "Saves the moved objects.
  TODO(port): re-render per type (TJ) and broadcasting."
  [db vk & _]
  (if-let [{:keys [file-id start-objects delta all-ids]} (moving db)]
    (let [db (dissoc db ::moving)]
      (if (= delta {:x 0 :y 0})
        db
        (-> (reduce-kv (fn [db _ o]
                         (let [moved (model/translate-object o delta)]
                           (-> (upd/update-object db moved)
                               (hooks/apply-hooks ::on-object-moved-hook moved delta vk))))
                       db start-objects)
            (sync-parents file-id all-ids)
            (reroute-connectors file-id all-ids upd/update-object)
            ;; Moved connectors re-route from their moved ends and waypoints.
            (as-> db (let [theme (flow/sub db :theme.state/theme file-id)
                           lookup #(get-in db [:items file-id :woc :items %])]
                       (reduce (fn [db id]
                                 (let [c (lookup id)]
                                   (if (connector? c) (upd/update-object db (connector/reroute c lookup theme)) db)))
                               db (keys start-objects)))))))
    db))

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
                (upd/update-object db (connector/reroute c lookup theme))
                db))
            db (get-in db [:items file-id :woc :items]))))

(defn rollback
  "Puts the objects back where they started."
  [db]
  (if-let [m (moving db)]
    (-> (place db m {:x 0 :y 0}) (dissoc ::moving))
    db))

(flow/reg-event ::rollback rollback)
