(ns board.multiplayer.moves
  "Other people's moves: while someone drags objects, the objects follow on
  this client too, as if moved here (the original registers their move among
  the moves, i5c, and draws the moving objects by their types' deltas, rYc,
  and the types' movement overlays, UOf in WOf). Their pointer is not here,
  so their moves are by delta from where they started. When a move ends the
  objects go back to where they are saved; the move's result arrives with
  the items.
  Original: i5c, j5c, f5c, the moves registry (aUc), main.js:215696-215760."
  (:require [board.multiplayer.state :as mp]
            [board.object.model.move :as model]
            [board.object.state.move :as move]
            [board.object.state.moving :as moving]
            [board.object.state.transient :as transient]
            [geom.rect :as rect]
            [uni.flow :as flow]))

(defn- item [db file-id id] (get-in db [:items file-id :woc :items id]))

(defn- movable?
  "Whether the object can follow a move: it is there, not deleted, not locked."
  [o]
  (and o (not (:deleted o)) (not (get-in o [:data :locked]))))

(defn- start
  "The move of objects `ids` of board `file-id` grabbed at `origin`:
  [m db], with each moving object's type having started it (OXc).
  Original: i5c."
  [db file-id ids origin]
  (let [top (into {} (for [id ids :let [o (item db file-id id)] :when (movable? o)] [id o]))
        objects (into top (for [id (move/descendant-ids db file-id (keys top))
                                :let [o (item db file-id id)]
                                :when o]
                            [id o]))
        ;; Connectors between moving objects move along (c5c).
        objects (into objects (for [o (move/carried-connectors db file-id (set (keys objects)))]
                                [(:item-id o) o]))]
    (when (seq top)
      (let [bounds (rect/bounding-rect (map model/snapping-rect (vals top)))
            start-pos (or origin (select-keys bounds [:x :y]))]
        (let [[m db] (moving/apply-to-moving {:file-id file-id
                                              :all-ids (set (keys objects))
                                              :selected-ids (set (keys top))
                                              :direct-ids (set (keys top))
                                              :with-pointer? true
                                              :start-objects objects
                                              :start-bounds bounds
                                              :start-pos start-pos
                                              :pos-offset {:x (- (:x bounds) (:x start-pos)) :y (- (:y bounds) (:y start-pos))}
                                              :delta {:x 0 :y 0}}
                                             db moving/on-movement-started)]
          ;; The connectors to re-route, found once.
          [(move/with-attached-connectors db m) db])))))

(defn- place
  "Draws the moving objects moved, each by its type's delta (rYc), and
  re-routes the connectors attached to them."
  [db {:keys [file-id all-ids start-objects attached-ids] :as m}]
  (-> (reduce-kv (fn [db _ o] (transient/upsert db (moving/moving-object o m))) db start-objects)
      (move/reroute-connectors file-id all-ids transient/upsert attached-ids)))

(defn- restore
  "Puts the objects of a move that is over back to where they are saved,
  with the connectors that were re-routed."
  [db {:keys [file-id all-ids start-objects]}]
  (let [ids (into (set (keys start-objects)) (map :item-id) (move/attached-connectors db file-id all-ids))]
    (reduce (fn [db id] (if-let [o (item db file-id id)] (transient/upsert db o) db)) db ids)))

(defn- moves-now
  "{connection [file-id {:ids :origin :delta}]} of everyone's moves."
  [db]
  (into {} (for [[file-id users] (::mp/mp db)
                 [connection {:keys [moving]}] users
                 :when moving]
             [connection [file-id moving]])))

(defn sync-moves
  "Makes the objects on the board follow the moves in the presence: new moves
  start, running ones go to their delta, finished ones put the objects back.
  Original: i5c, j5c."
  [db]
  (let [wanted (moves-now db)
        known (::moves db)
        db (reduce (fn [db [connection {:keys [m ids]}]]
                     (if (= ids (get-in wanted [connection 1 :ids]))
                       db
                       (restore db m)))
                   db known)
        known (into {} (filter (fn [[connection {:keys [ids]}]] (= ids (get-in wanted [connection 1 :ids]))) known))
        result (reduce (fn [{:keys [db moves]} [connection [file-id {:keys [ids origin delta]}]]]
                         (let [{:keys [m]} (get moves connection)
                               [m db] (if m [m db] (or (start db file-id ids origin) [nil db]))]
                           (if-not m
                             {:db db :moves moves}
                             (let [[m db] (if (= delta (:delta m)) [m db] (moving/apply-to-moving (assoc m :delta delta) db moving/on-movement-updated))]
                               {:db (place db m) :moves (assoc moves connection {:ids ids :m m})}))))
                       {:db db :moves known} wanted)]
    (assoc (:db result) ::moves (:moves result))))

(flow/reg-event ::sync sync-moves)

(flow/reg-sub ::movement-overlays
              ;; [[id overlay]] of the objects other people move that draw one
              ;; above the board. Original: hYc, WOf.
              (fn [db]
                (into [] (for [[_ {:keys [m]}] (::moves db)
                               id (:all-ids m)
                               :let [o (item db (:file-id m) id)]
                               :when o
                               :let [overlay (moving/movement-overlay o m db)]
                               :when overlay]
                           [id overlay]))))
