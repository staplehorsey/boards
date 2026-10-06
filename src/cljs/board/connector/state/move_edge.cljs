(ns board.connector.state.move-edge
  "Dragging a run of a selected elbow connector, which pins it there. The
  runs beside it that the route keeps as they are get pinned too while it
  moves (auto-pins), and are let go again where the route doesn't need
  them. Original: board.connector.state.move-edge (QGg, RGg, UGg with JGg,
  KBd, LBd, MGg, SGg, EBd) and board.connector.views.elbow (hoh, Mki, Qki).
  While the run moves, the connector is only drawn moved, from a copy in the
  render objects (RI); it is saved when the run is let go (UGg)."
  (:require [board.canvas.pointer.handle :as handle]
            [board.canvas.pointer.views]
            [board.connector.model :as model]
            [board.connector.model.elbow :as elbow]
            [board.grid.state :as grid]
            [board.guides.model :as guides]
            [board.guides.state]
            [board.guides.state.alignment :as alignment]
            [board.guides.state.toggle]
            [board.input.state]
            [board.object.state.transient :as transient]
            [board.object.state.upd :as upd]
            [board.tool.state :as tool]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [items.state :as items]
            [theme.state]
            [uni.flow :as flow]))

(flow/reg-sub ::moving-edge ::moving)

(defn- object-of [db id] (when id (items/get-item db id)))

(defn- reroute [db vk connector]
  (let [data (:data connector)]
    (model/route connector (object-of db (:from-id data)) (object-of db (:to-id data))
                 (flow/sub db :theme.state/theme (:file-id vk))
                 (model/items-siblings (get-in db [:items (:file-id vk) :woc :items])))))

(defn- router
  "The runs `connector` routes to with `edges`. Original: KGg."
  [db vk connector]
  (fn [edges] (get-in (reroute db vk (assoc-in connector [:data :edges] (vec edges))) [:data :edges])))

;; ---------------------------------------------------------------------------
;; Pinned runs and where they sit in the route. Original: FBd, HBd, IBd.

(defn- run-key [e] (if (some? (:x e)) [:x (:x e)] [:y (:y e)]))

(defn- pinned-places
  "For each pinned run of `edges` whose key is in `ks`: the keys of the runs
  before it, its own and after it. Original: HBd."
  [edges ks]
  (let [c (vec edges)]
    (vec (keep-indexed (fn [d g]
                         (when (and (elbow/pinned? g) (ks (run-key g)))
                           [(some-> (get c (dec d)) run-key) (run-key g) (some-> (get c (inc d)) run-key)]))
                       c))))

(defn- pinned-keys
  "Original: IBd."
  [edges]
  (into #{} (comp (filter elbow/pinned?) (map run-key)) edges))

(defn- unpin [e] (dissoc e :c))
(defn- auto [e] (assoc e :c true))

(defn auto-pins
  "Pins the automatic runs beside run `b` of `edges` that pinning them leaves
  the route as it is: {:edges :auto-pins}. Original: KBd."
  [edges b route]
  (let [a (vec edges)
        g (dec (count a))
        k (pinned-keys (update a b unpin))
        d (fn [q] (pinned-places (route (update q b unpin)) k))
        m (d a)]
    (reduce (fn [{t :edges :as q} r]
              (let [v (get t r)]
                (if (and (< 0 r g) (not= r b) v (not (elbow/pinned? v)) (number? (or (:x v) (:y v))))
                  (let [t (update t r unpin)]
                    (if (= (d t) m) {:edges t :auto-pins (conj (:auto-pins q) (get t r))} q))
                  q)))
            {:edges a :auto-pins #{}} [(dec b) (inc b)])))

(defn release-auto-pins
  "Lets go of the auto-pinned runs of `edges` (first or last pinned) that
  the route keeps without them. Original: LBd."
  [edges pins route]
  (if (empty? pins)
    (vec edges)
    (let [g (into #{} (map run-key) pins)
          d (fn [t] (and (elbow/pinned? t) (g (run-key t))))]
      (loop [a (vec edges)]
        (let [b (keep-indexed (fn [t v] (when (elbow/pinned? v) t)) a)
              k (first b) m (last b)
              q (route a)
              r (fn [n]
                  (when (and n (d (get a n)))
                    (let [n' (update a n auto)
                          t (pinned-keys n')]
                      (when (= (pinned-places q t) (pinned-places (route n') t)) n'))))
              b (or (r k) (when (not= m k) (r m)))]
          (if b (recur b) a))))))

(defn- with-end-runs
  "The runs with the moved one (`b`, with its :index) pinned, an empty
  automatic run added at an end it is moved from. Original: JGg."
  [a b]
  (let [i (:index b)]
    (when (and (int? i) (<= 0 i) (< i (count a)))
      (let [first? (zero? i)
            last? (= (count a) (inc i))
            g (auto (if (some? (:x b)) {:y 0} {:x 0}))
            [b c] (cond (and first? last?) [(update b :index inc) (conj (into [g] a) g)]
                        first? [(update b :index inc) (into [g] a)]
                        last? [b (conj (vec a) g)]
                        :else [b (vec a)])]
        {:edges-before a :edges (assoc c (:index b) (dissoc b :index)) :edge b}))))

(defn- placed
  "`connector` with run `edge` placed, the auto-pins let go where they can.
  Original: LGg."
  [db vk connector {:keys [edges auto-pins]} edge]
  (let [d (assoc-in connector [:data :edges] (assoc edges (:index edge) (unpin (dissoc edge :index))))]
    (assoc-in d [:data :edges] (release-auto-pins (get-in d [:data :edges]) auto-pins (router db vk connector)))))

(defn- ends-auto
  "The first and last runs automatic again unless run `i` is one of them.
  Original: SGg."
  [connector i]
  (update-in connector [:data :edges]
             (fn [c]
               (let [c (vec c)
                     d (fn [k m] (if (not= m i) (update k m auto) k))
                     g (if (seq c) (d c 0) c)]
                 (if (next c) (d g (dec (count c))) g)))))

(defn- pin-between
  "The runs between the first and last pinned ones pinned. Original: EBd."
  [edges]
  (let [b (keep-indexed (fn [g k] (when (elbow/pinned? k) g)) edges)]
    (if (< (count b) 2)
      (vec edges)
      (let [c (first b) d (last b)]
        (vec (map-indexed (fn [g k] (if (< c g d) (unpin k) k)) edges))))))

(defn- snapped
  "The pointer snapped to the ends' centers and the snap points in view
  (with connectors' runs), else the grid; not with no-snap. Original: MGg."
  [db vk connector pos]
  (if (flow/sub db :board.guides.state.toggle/no-snap?)
    pos
    (let [{:keys [from-id to-id from-rel to-rel from-pos to-pos]} (:data connector)
          ends [(model/end-center (object-of db from-id) from-rel from-pos)
                (model/end-center (object-of db to-id) to-rel to-pos)]]
      (guides/snap-pos pos (flow/sub db :board.guides.state/snap-distance vk)
                       (concat ends (alignment/active-snap-points db vk :connector-edges? true))
                       (flow/sub db ::grid/grid-size vk)))))

;; ---------------------------------------------------------------------------
;; The drag.

(defn edge-drag-start
  "Original: QGg."
  [db vk id edge]
  (let [connector (items/get-item db id)]
    (if-let [{:keys [edge] :as c} (when connector (with-end-runs (get-in connector [:data :edges]) edge))]
      (let [{:keys [edges auto-pins]} (auto-pins (:edges c) (:index edge) (router db vk connector))]
        (assoc-in db [::moving :snapshot] (assoc c :edges edges :auto-pins auto-pins)))
      db)))

(defn edge-drag-update
  "Moves the run to the pointer, once it has gone 5px. Original: Mki (QGg,
  RGg)."
  [db vk id index page-xy]
  (let [{:keys [start moved?]} (::moving db)
        moved? (or moved? (<= 5 (js/Math.abs (- (:x page-xy) (:x start)))) (<= 5 (js/Math.abs (- (:y page-xy) (:y start)))))
        connector (items/get-item db id)
        edge (get-in connector [:data :edges index])]
    (if (and moved? connector (or (:snapshot (::moving db)) edge))
      (let [db (if (:snapshot (::moving db))
                 db
                 (edge-drag-start db vk id (assoc edge :index index)))
            {:keys [snapshot]} (::moving db)]
        (if-not snapshot
          db
          (let [pos (snapped db vk connector (flow/sub db ::viewport/window->board-pos vk page-xy))
                e (:edge snapshot)
                e (if (some? (:x e)) (assoc e :x (:x pos)) (assoc e :y (:y pos)))
                c (placed db vk connector snapshot e)]
            (-> (cond-> (update db ::moving assoc :moved? true :edge e)
                  (not (:moved? (::moving db)))
                  (tool/select-sec-tool {:type :move-edge :cursor (if (some? (:x e)) "ew-resize" "ns-resize")}))
                (transient/upsert (reroute db vk c))))))
      db)))

(defn edge-drag-finish
  "Original: Qki (UGg)."
  [db vk id]
  (let [{:keys [moved? snapshot edge]} (::moving db)
        db (-> (dissoc db ::moving) (tool/unselect-sec-tool))
        connector (items/get-item db id)]
    (if (and moved? snapshot edge connector)
      (let [b (ends-auto (placed db vk connector snapshot edge) (:index edge))
            routed (get-in (reroute db vk b) [:data :edges])
            c (assoc-in b [:data :edges] (release-auto-pins (pin-between routed) (:auto-pins snapshot) (router db vk b)))]
        (-> (upd/update-object db (reroute db vk c))
            (undo/reg-checkpoint :selected-object-ids #{id} :operation :undo/move-edge)))
      ;; Let go without a saved route: the connector is drawn as saved again
      ;; (HDh).
      (cond-> db (and moved? connector) (transient/upsert connector)))))

(defn edge-drag-cancel
  "Escape: the connector is drawn as saved again. Original: the cancel of hoh."
  [db _vk id]
  (let [connector (items/get-item db id)]
    (cond-> (-> (dissoc db ::moving) (tool/unselect-sec-tool))
      connector (transient/upsert connector))))

;; ---------------------------------------------------------------------------
;; Double click on a run's handle. Original: OBd, PBd, WGg with NBd, MBd, DBd.

(defn- run-span
  "How far the runs beside run `b` of `edges` lie apart across its axis.
  Original: MBd."
  [edges b]
  (let [axis (if (some? (:x (get edges b))) :y :x)
        before (get-in edges [(dec b) axis])
        after (get-in edges [(inc b) axis])]
    (if (and (number? before) (number? after)) (js/Math.abs (- after before)) 0)))

(defn- unpin-run
  "Lets the pinned run `b` of `edges` go, with the pinned runs that go with it
  (the group beside it with the shorter spans). Original: NBd."
  [edges b]
  (let [c (vec edges)
        lo (loop [m b] (if (and (pos? m) (elbow/pinned? (get c (dec m)))) (recur (dec m)) m))
        hi (loop [m b] (if (and (< (inc m) (count c)) (elbow/pinned? (get c (inc m)))) (recur (inc m)) m))
        before (transduce (map #(run-span c %)) + 0 (range lo b))
        after (transduce (map #(run-span c %)) + 0 (range (inc b) (inc hi)))
        [from to] (if (or (< before after) (and (= before after) (< (- b lo) (- hi b)))) [lo b] [b hi])]
    (reduce (fn [m i] (update m i auto)) c (range from (inc to)))))

(defn- end-run
  "Which end, :from or :to, run `i` of `data` leaves from, when that end
  has an anchor axis it can swap. Original: DBd."
  [{:keys [edges from-rel to-rel]} i]
  (let [adjustable? (fn [rel] (and (some? (:a rel)) (not (:locked? rel))))]
    (cond (and (= i 0) (adjustable? from-rel)) :from
          (and (= i (dec (count edges))) (adjustable? to-rel)) :to)))

(defn run-toggleable?
  "Whether a double click on run `i` of `connector` does something: it is
  pinned, or it leaves from an end whose anchor axis can swap. Original: OBd."
  [connector i]
  (let [data (:data connector)
        run (get (vec (:edges data)) i)]
    (boolean (and run (or (elbow/pinned? run) (end-run data i))))))

(defn toggle-run
  "`connector` with run `i` let go if pinned, or its end's anchor axis
  swapped. Original: PBd."
  [connector i]
  (let [data (:data connector)
        edges (vec (:edges data))
        run (get edges i)
        swap {:x :y :y :x}]
    (cond
      (nil? run) connector
      (elbow/pinned? run) (assoc-in connector [:data :edges] (unpin-run edges i))
      :else
      (case (end-run data i)
        :from (update connector :data #(-> % (update-in [:from-rel :a] swap) (dissoc :from-internal?)))
        :to (update connector :data #(-> % (update-in [:to-rel :a] swap) (dissoc :to-internal?)))
        connector))))

(defn toggle-run-event
  "Original: WGg."
  [db vk id i]
  (let [connector (items/get-item db id)
        c (some-> connector (toggle-run i))]
    (if (and c (not= c connector))
      (-> (upd/update-object db (reroute db vk c))
          (undo/reg-checkpoint :selected-object-ids #{id} :operation :undo/remove-edge))
      db)))

(flow/reg-event ::toggle-run toggle-run-event)

(defn start-drag!
  "A press on an edge handle. The pointer runner owns the drag, so Escape
  cancels it. Original: hoh."
  [vk id index ^js e]
  (when (zero? (.-button e))
    (.stopPropagation e)
    (.preventDefault e)
    (let [page (fn [^js e] {:x (.-pageX e) :y (.-pageY e)})]
      (handle/start! vk e {:start [(fn [db start] (assoc db ::moving {:start start :moved? false :id id})) (page e)]
                           :move (fn [^js e] [edge-drag-update vk id index (page e)])
                           :finish [edge-drag-finish vk id]
                           :cancel [edge-drag-cancel vk id]}))))
