(ns board.multiplayer.moves
  "Other people's moves: while someone drags objects, the objects follow on
  this client too, as if moved here (the original registers their move among
  the moves, i5c, and draws the moving objects by their types' deltas, rYc,
  and the types' movement overlays, UOf in WOf). Their pointer is not here,
  so their moves are by delta from where they started.
  Original: i5c, j5c, f5c, the moves registry (aUc), main.js:215696-215760.

  Drawn smoothly (docs/REALTIME.md): the delta drawn is the move's track in
  board.multiplayer.smooth (a little in the past, between the samples, with
  late ones predicted), set every frame while it changes (`frame`).

  When a move ends, the objects stay where they are drawn: the end of the
  move plays out, and they wait there for the move's result (the items,
  which may come after the end of the move or before it). Then they ease
  into where the result has them (a `settle`), or, if no result comes within
  `hold-ms`, back to where they are saved. The original puts them back at
  once (the objects jumped back to where they started, then to where they
  were dropped). A move of others' objects that arrives with the items (no
  move was seen: a change made elsewhere, or a write of ours the server
  merged differently) eases there the same way, rather than jumping."
  (:require [board.input.state]
            [board.multiplayer.smooth :as smooth]
            [board.multiplayer.state :as mp]
            [board.object.model.move :as model]
            [board.object.state.move :as move]
            [board.object.state.moving :as moving]
            [board.object.state.transient :as transient]
            [board.resize.state :as resize]
            [geom.rect :as rect]
            [uni.flow :as flow]))

(def ^:private hold-ms
  "How long ended moves (and resizes) wait for their result before going back:
  longer than a busy server takes to save it (a write is acknowledged in
  ~100-500 ms under the load test's load)."
  4000)

(def ^:private settle-ms
  "How long objects take to ease into where they are saved."
  180)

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

(defn- move-to
  "Move `m` drawn at `delta`: [m db]."
  [db m delta]
  (if (= delta (:delta m))
    [m db]
    (let [[m db] (moving/apply-to-moving (assoc m :delta delta) db moving/on-movement-updated)]
      [m (place db m)])))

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

(defn- point [[x y]] {:x x :y y})

(defn- drawn-delta
  "The delta to draw `connection`'s move at, at `at`: its track's, else
  the last one heard."
  [connection heard at]
  (or (some-> (smooth/value connection :move at) point) heard))

(defn- saved-bounds [db {:keys [file-id selected-ids]}]
  (some->> (keep #(item db file-id %) selected-ids) seq (map model/snapping-rect) rect/bounding-rect))

(defn- result-in?
  "Whether the result of ended move `m` is in: its objects are saved
  elsewhere than where it started them (or are gone)."
  [db {:keys [file-id selected-ids start-objects]}]
  (some (fn [id]
          (let [o (item db file-id id)]
            (or (nil? o) (:deleted o)
                (not= (get-in o [:data :rect]) (get-in start-objects [id :data :rect])))))
        selected-ids))

(defn- settle
  "Eases the objects of `m` (drawn now at its :delta) into where they are
  saved: [settle db], nil settle when there's nothing to ease."
  [db {:keys [file-id selected-ids start-bounds delta] :as m} at]
  (let [saved (saved-bounds db m)
        from (when (and saved start-bounds delta)
               {:x (- (+ (:x start-bounds) (:x delta)) (:x saved))
                :y (- (+ (:y start-bounds) (:y delta)) (:y saved))})
        far (some-> from ((fn [{:keys [x y]}] (js/Math.hypot x y))))]
    (if (and far (> far 0.5) (< far smooth/snap-distance))
      (if-let [[m2 db] (start (restore db m) file-id selected-ids nil)]
        (let [[m2 db] (move-to db m2 from)]
          [{:m m2 :from from :t0 at} db])
        [nil (restore db m)])
      [nil (restore db m)])))

(defn- ease [f] (- 1 (js/Math.pow (- 1 (min 1 (max 0 f))) 3)))

(defn- locally-moving [db] (or (:all-ids (moving/fast-move db)) #{}))

;; ---------------------------------------------------------------------------
;; Others' resizes (beyond the original, which shows a resize once saved): the
;; resized objects are drawn every frame at the selection's rect as it is played
;; back (its :resize track), each resized as a resize here would resize it from
;; where it was when the resize began (board.resize.state/resized), into the
;; render copy only. The resize writes as it goes; what it writes is drawn over
;; until the resize ends, plays out, and its result is in (or `hold-ms` passed).

(defn- resizes-now
  "{connection [file-id resizing]} of everyone's resizes."
  [db]
  (into {} (for [[file-id users] (::mp/mp db)
                 [connection {:keys [resizing]}] users
                 :when resizing]
             [connection [file-id resizing]])))

(defn- resize-begun [db file-id {:keys [ids from]}]
  (let [objects (into {} (for [id ids :let [o (item db file-id id)] :when (movable? o)] [id o]))]
    (when (seq objects) {:file-id file-id :ids ids :from from :start-objects objects})))

(defn- resize-to
  "Draws the objects of resize `r` at the selection rect `to`."
  [db {:keys [from start-objects info] :as r} to]
  (if (or (nil? to) (= to (:to r)))
    [r db]
    (let [ctx (assoc (select-keys info [:horiz :vert :symmetric? :lock-aspect?])
                     :objects (vals start-objects) :sel-rect from :new-sel-rect to)]
      [(assoc r :to to)
       (reduce-kv (fn [db _ o]
                    (if-let [sized (resize/resized db o o (resize/scale-rect (get-in o [:data :rect]) from to) nil ctx)]
                      (transient/upsert db sized)
                      db))
                  db start-objects)])))

(defn- resize-result-in?
  "Whether resized objects are saved at the size the resize drew them, or gone."
  [db {:keys [file-id start-objects]}]
  (some (fn [[id o]]
          (let [saved (item db file-id id)]
            (or (nil? saved) (:deleted saved)
                (not= (get-in saved [:data :rect]) (get-in o [:data :rect])))))
        start-objects))

(defn- rect-of [[x y w h]] (when (and (number? w) (number? h) (pos? w) (pos? h)) {:x x :y y :width w :height h}))

(defn- sync-resizes [db at]
  (let [wanted (resizes-now db)
        [db known]
        (reduce (fn [[db known] [connection {:keys [ids ending] :as r}]]
                  (let [w (get wanted connection)
                        same? (and w (= ids (:ids (second w))))]
                    (cond
                      (or same? (and (nil? w) (smooth/moving? connection :resize at)))
                      (let [[r db] (resize-to db (cond-> r same? (assoc :info (second w)))
                                              (or (rect-of (smooth/value connection :resize at)) (:to (second w))))]
                        [db (assoc known connection (cond-> r (not same?) (assoc :ending (or ending at))))])
                      ;; Ended: held where drawn until the result is in.
                      (and (nil? w) (not (resize-result-in? db r)) (< (- at (or ending at)) hold-ms))
                      [db (assoc known connection (assoc r :ending (or ending at)))]
                      :else [(restore db {:file-id (:file-id r) :all-ids (set (keys (:start-objects r)))
                                          :start-objects (:start-objects r)})
                             known])))
                [db {}] (::resizes db))
        [db known] (reduce (fn [[db known] [connection [file-id resizing]]]
                             (if (contains? known connection)
                               [db known]
                               (if-let [r (resize-begun db file-id resizing)]
                                 (let [[r db] (resize-to db (assoc r :info resizing)
                                                         (or (rect-of (smooth/value connection :resize at)) (:to resizing)))]
                                   [db (assoc known connection r)])
                                 [db known])))
                           [db known] wanted)]
    (assoc db ::resizes known)))

(defn sync-moves
  "Makes the objects on the board follow the moves in the presence at local
  time `at` (now when not given): new moves start, running ones go to their
  drawn delta, ended ones play out, wait for their result and ease into it
  (see the namespace). Original: i5c, j5c."
  ([db] (sync-moves db (smooth/now)))
  ([db at]
   (let [wanted (moves-now db)
         local (locally-moving db)
         ;; Moves known: running on, or ending.
         [db known settles]
         (reduce (fn [[db known settles] [connection {:keys [ids m ending] :as e}]]
                   (let [w (get wanted connection)]
                     (cond
                       ;; Running on.
                       (and w (= ids (:ids (second w))))
                       (let [[m db] (move-to db m (drawn-delta connection (:delta (second w)) at))]
                         [db (assoc known connection (assoc e :m m :ending nil)) settles])
                       ;; Ended (or another move began): the end plays out, then it waits for the result.
                       ;; (A press that moved nothing, a click, is over at once.)
                       (and (nil? w) (smooth/moving? connection :move at) (not= [0 0] (smooth/last-value connection :move)))
                       (let [[m db] (move-to db m (drawn-delta connection (:delta m) at))]
                         [db (assoc known connection (assoc e :m m :ending (or ending at))) settles])
                       (and (nil? w) (not (result-in? db m)) (< (- at (or ending at)) hold-ms)
                            (not= {:x 0 :y 0} (:delta m)))
                       [db (assoc known connection (assoc e :ending (or ending at))) settles]
                       :else
                       (let [[s db] (settle db m at)]
                         [db known (cond-> settles s (assoc [connection at] s))]))))
                 [db {} (::settles db {})] (::moves db))
         ;; Moves begun.
         [db known] (reduce (fn [[db known] [connection [file-id {:keys [ids origin delta]}]]]
                              (if (contains? known connection)
                                [db known]
                                (if-let [[m db] (start db file-id ids origin)]
                                  (let [[m db] (move-to db m (drawn-delta connection delta at))]
                                    [db (assoc known connection {:ids ids :m m})])
                                  [db known])))
                            [db known] wanted)
         busy (into local (mapcat (comp :all-ids :m val)) known)
         ;; Easing into place, unless the objects move again (here or by someone).
         ;; (One begun with the items starts with the first frame drawn after them,
         ;; which may come late on a busy client: it is not skipped.)
         [db settles] (reduce-kv (fn [[db settles] k {:keys [m from t0]}]
                                   (let [t0 (or t0 at)
                                         f (ease (/ (- at t0) settle-ms))]
                                     (cond
                                       (some busy (:all-ids m)) [db (dissoc settles k)]
                                       (>= f 1) [(restore db m) (dissoc settles k)]
                                       :else (let [[m db] (move-to db m {:x (* (:x from) (- 1 f)) :y (* (:y from) (- 1 f))})]
                                               [db (assoc settles k {:m m :from from :t0 t0})]))))
                                 [db settles] settles)]
     (-> (assoc db ::moves known ::settles settles)
         (sync-resizes at)))))

(flow/reg-event ::sync sync-moves)

(defn redraw
  "Draws others' moves and the settles again where they are (the items they
  move have just been put into the render copy as saved)."
  [db]
  (as-> (reduce (fn [db {:keys [m]}] (place db m)) db (concat (vals (::moves db)) (vals (::settles db)))) db
    (reduce (fn [db [connection r]]
              (let [to (:to r)
                    [r db] (resize-to db (dissoc r :to) to)]
                (assoc-in db [::resizes connection] r)))
            db (::resizes db))))

(defn busy?
  "Whether moves or settles are drawn: frames should go on."
  [db]
  (boolean (or (seq (::moves db)) (seq (::settles db)) (seq (::resizes db)))))

(defn settle-changes
  "Objects others changed (`before`: {id the render copy drawn before}) that
  were only moved: eased from where they were drawn into where they are now,
  unless a move here or of someone else draws them, or the jump is too far
  to be a move (it is drawn as one)."
  [db file-id before]
  (let [at (smooth/now)
        busy (-> (locally-moving db)
                 (into (mapcat (comp :all-ids :m val)) (::moves db))
                 (into (mapcat (comp keys :start-objects val)) (::resizes db)))
        editing (flow/sub db :board.input.state/input-object-id)]
    (reduce-kv
     (fn [db id was]
       (let [now (item db file-id id)
             a (get-in was [:data :rect]) b (get-in now [:data :rect])]
         (if (and a b (not (:deleted now)) (not (contains? busy id)) (not= id editing)
                  (= (:width a) (:width b)) (= (:height a) (:height b))
                  (not= [(:x a) (:y a)] [(:x b) (:y b)])
                  (< (js/Math.hypot (- (:x a) (:x b)) (- (:y a) (:y b))) smooth/snap-distance)
                  ;; Not an object others' move or a settle already draws.
                  (not (some #(contains? (:all-ids (:m %)) id) (vals (::settles db)))))
           (if-let [[m db] (start db file-id [id] nil)]
             (let [from {:x (- (:x a) (:x b)) :y (- (:y a) (:y b))}
                   [m db] (move-to db m from)
                   ;; (A frame's settle carries the objects in it: theirs of their own go.)
                   inside (fn [s] (every? (:all-ids m) (:all-ids (:m s))))]
               (-> db
                   (update ::settles #(into {} (remove (comp inside val)) %))
                   (assoc-in [::settles [id at]] {:m m :from from :t0 nil})))
             db)
           db)))
     db before)))

(flow/reg-sub ::movement-overlays
              ;; [[id overlay]] of the objects other people move that draw one
              ;; above the board. Original: hYc, WOf.
              (fn [db]
                (into [] (for [[_ {:keys [m]}] (concat (::moves db) (::settles db))
                               id (:all-ids m)
                               :let [o (item db (:file-id m) id)]
                               :when o
                               :let [overlay (moving/movement-overlay o m db)]
                               :when overlay]
                           [id overlay]))))

;; Every frame while others' moves are drawn: each at its delta now.
(defonce ^:private drawer
  (smooth/on-frame! ::moves
                    (fn [at]
                      (when (busy? @flow/app-db)
                        (flow/dispatch-sync ::sync at)
                        (busy? @flow/app-db)))))
