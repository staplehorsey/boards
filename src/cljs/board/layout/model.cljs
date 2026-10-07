(ns board.layout.model
  "The layered auto-layout of objects and their connectors: the graph handed
  to ELK (elk.layered through elkjs, as the original), what comes back put
  on the objects and the connectors' routes. Original: the flowchart layout
  code, main.js:265780-266650 (b_e, C0e, F0e, E_e, J_e, I_e, z_e, q0e, x0e,
  k0e) with the ELK worker (v_f, x_f, w_f).

  A graph here is {:children [node …] :edges [edge …]}: a node is
  {:id name :object o :index i :width w :height h :children graph?}, an edge
  {:from name :to name :label lines :width w :height h :id n}. Names are
  ELK's ids (b_e); edges carry a number."
  (:require ["elkjs/lib/elk-worker.min.js" :as elk-worker]
            [board.object.model :as object-model]
            [board.text.layout :as layout]
            [clojure.string :as str]
            [geom.rect :as rect]))

;; ---------------------------------------------------------------------------
;; The ELK worker. Original: v_f (the worker's dispatcher called directly, so
;; a layout is synchronous and mutates the graph it is given).

(defonce ^:private dispatcher
  (delay
    (let [worker (js/Reflect.construct (.-Worker elk-worker) #js [])
          dispatch (.. worker -dispatcher -saveDispatch)]
      (set! (.-onmessage worker)
            (fn [^js m] (when-let [e (some-> m .-data .-error)] (js/console.warn "ELK failed" e))))
      (dispatch #js {:data #js {:cmd "register" :algorithms #js ["layered"]}})
      dispatch)))

(defn- run-elk!
  "Lays out the ELK graph `g` in place."
  [g]
  (@dispatcher #js {:data #js {:cmd "layout" :graph g}}))

;; ---------------------------------------------------------------------------
;; Objects

(defn connector? [object] (= :connector (get-in object [:data :object-type])))

(defn- parent-of "Original: Ux." [object] (get-in object [:data :parent-object-id]))

(defn- rect-of [object] (get-in object [:data :rect]))

(defn- block-texts [object]
  (->> (get-in object [:data :content]) (sort-by (comp str :idx val)) (map (comp layout/block-text val))))

(defn label-lines
  "The non-blank lines of a connector's or frame's text, nil without.
  Original: D0e."
  [object]
  (not-empty (vec (remove str/blank? (block-texts object)))))

(defn node-name
  "The id an object has in the ELK graph: its text made into letters, digits
  and _ (20 at most) and the first 8 characters of its id. Original: b_e."
  [object]
  (let [text (apply str (block-texts object))
        t (when-not (str/blank? text)
            (let [t (-> text (str/replace #"[^a-zA-Z0-9]+" "_") (str/replace #"^_|_$" ""))]
              (when-not (str/blank? t) (subs t 0 (min 20 (count t))))))
        id (str (:item-id object))]
    (str (if t (str t "_") "node_") (subs id 0 (min 8 (count id))))))

;; ---------------------------------------------------------------------------
;; Ordering the nodes of a level. Original: A0e, B0e and C0e.

(defn- axis-tuple
  "How the nodes are measured for `direction`: [sort key, start, tie-break,
  size] along the flow. Original: A0e."
  [direction]
  (fn [object]
    (let [{:keys [x y width height] :or {x 0 y 0 width 0 height 0}} (rect-of object)]
      (case direction
        :orientation/lr [(+ x (/ width 2)) x y width]
        :orientation/bt [(- (+ y (/ height 2))) y x height]
        :orientation/rl [(- (+ x (/ width 2))) x y width]
        [(+ y (/ height 2)) y x height]))))

(defn- group-rows
  "Each name as [row tie-break name]: names sorted along the flow share a
  row while they overlap the row's extent by half or more. Original: B0e."
  [names tuple]
  (loop [[n & more :as todo] (sort-by (comp first tuple) names) acc {} row 0 lo ##Inf hi ##-Inf]
    (if (empty? todo)
      acc
      (let [[_ start tie size] (tuple n)
            end (+ start size)
            t (min size (- hi lo))
            overlap (max 0 (- (min hi end) (max lo start)))]
        (if (and (pos? t) (>= (/ overlap t) 0.5))
          (recur more (assoc acc n [row tie n]) row (min lo start) (max hi end))
          (recur more (assoc acc n [(inc row) tie n]) (inc row) start end))))))

(defn order-nodes
  "`objects` of a level in the order they are handed to ELK: topologically
  by the edges between them (a node once everything pointing at it is out),
  in rows along the flow where free to choose, the nodes in a cycle last.
  `names` gives an object id's name. Original: C0e."
  [objects edges direction names]
  (if (<= (count objects) 1)
    objects
    (let [tuple (axis-tuple direction)
          by-name (into {} (map (fn [o] [(names (:item-id o)) o])) objects)
          all (set (keys by-name))
          rows (group-rows all (fn [n] (tuple (by-name n))))
          cmp (fn [a b] (compare (rows a) (rows b)))
          edges (filter #(and (all (:from %)) (all (:to %))) edges)
          indegree (reduce (fn [m e] (update m (:to e) (fnil inc 0))) {} edges)
          out (reduce (fn [m e] (update m (:from e) (fnil conj []) (:to e))) {} edges)
          start (into (sorted-set-by cmp) (filter #(zero? (get indegree % 0))) all)
          sorted (loop [done [] indegree indegree queue start]
                   (if-let [n (first queue)]
                     (let [[indegree queue]
                           (reduce (fn [[deg q] to]
                                     (let [deg (update deg to dec)]
                                       [deg (if (zero? (deg to)) (conj q to) q)]))
                                   [indegree (disj queue n)] (get out n))]
                       (recur (conj done n) indegree queue))
                     done))
          rest-names (sort cmp (remove (set sorted) all))]
      (mapv by-name (into sorted rest-names)))))

;; ---------------------------------------------------------------------------
;; The graph. Original: F0e (G0e).

(defn- ancestor-chain
  "`id`'s parents, nearest first. Original: W_e."
  [id parents]
  (loop [out [] id id]
    (if-let [p (parents id)] (recur (conj out p) p) out)))

(defn- common-parent
  "The container two nodes share, as the original finds it: the last of the
  parents their chains (nearest first) agree on, from the start. Original: X_e."
  [a b parents]
  (let [as (ancestor-chain a parents) bs (ancestor-chain b parents)
        n (loop [d 0]
            (if (and (< d (min (count as) (count bs))) (= (as d) (bs d))) (recur (inc d)) d))]
    (when (pos? n) (as (dec n)))))

(defn edge-desc
  "An edge of the graph for connector `c`, nil unless both its ends are in
  `names`. Original: E0e."
  [c names]
  (let [from (names (get-in c [:data :from-id])) to (names (get-in c [:data :to-id]))]
    (when (and from to)
      (let [{:keys [width height]} (get-in c [:data :text-rect])]
        {:from from :to to :label (label-lines c) :width width :height height}))))

(defn build-graph
  "The graph for `objects` (the nodes and connectors laid out): the nodes in
  the objects they lie in (frames, groups), ordered per level, the edges in
  the container two nodes share. Original: F0e."
  [objects direction]
  (let [nodes (remove connector? objects)
        conns (filter connector? objects)
        names (into {} (map (juxt :item-id node-name)) nodes)
        ids (set (map :item-id nodes))
        parents (into {} (keep (fn [o] (when-let [p (ids (parent-of o))] [(:item-id o) p]))) nodes)
        containers (set (vals parents))
        by-container (group-by :container
                               (keep (fn [c]
                                       (when-let [d (edge-desc c names)]
                                         (assoc d :container (common-parent (get-in c [:data :from-id])
                                                                            (get-in c [:data :to-id]) parents)
                                                  :connector c)))
                                     conns))
        counter (volatile! 0)
        level (fn level [container base]
                (let [objs (filter #(let [p (parent-of %)]
                                      (if (nil? container) (or (nil? p) (not (ids p))) (= p container)))
                                   nodes)
                      es (map #(dissoc % :container) (get by-container container []))
                      ordered (order-nodes objs es direction #(names %))
                      index (into {} (map-indexed (fn [i o] [(names (:item-id o)) i])) ordered)
                      children (vec (map-indexed
                                     (fn [i o]
                                       (let [full (object-model/full-rect o)]
                                         (cond-> {:id (names (:item-id o)) :object o :index (+ base i)
                                                  :width (:width full) :height (:height full)
                                                  :label (label-lines o)
                                                  :shape (or (get-in o [:data :shape-type]) :rect)
                                                  :rotation (or (get-in o [:data :angle]) 0)}
                                           (containers (:item-id o))
                                           (assoc :children (level (:item-id o) (+ base i 1))))))
                                     ordered))
                      es (->> es
                              (sort-by (fn [e] [(get index (:from e) 999999) (get index (:to e) 999999)]))
                              (mapv #(assoc % :id (vswap! counter inc))))]
                  {:children children :edges es}))]
    (assoc (level nil 0) :direction direction)))

;; ---------------------------------------------------------------------------
;; Handing it to ELK. Original: J_e, E_e, w_f, x_f.

(def ^:private directions
  {:orientation/td "DOWN" :orientation/bt "UP" :orientation/lr "RIGHT" :orientation/rl "LEFT"})

(def ^:private spacing-options
  "Original: J_e (the default spacing)."
  {"elk.spacing.nodeNode" 72 "elk.spacing.edgeNode" 12 "elk.spacing.edgeEdge" 12
   "elk.layered.spacing.edgeNodeBetweenLayers" 48 "elk.layered.spacing.nodeNodeBetweenLayers" 48
   "elk.layered.spacing.edgeEdgeBetweenLayers" 12})

(defn- layout-options [direction]
  (merge spacing-options
         {"elk.layered.mergeEdges" false
          "elk.layered.crossingMinimization.strategy" "LAYER_SWEEP"
          "elk.separateConnectedComponents" true
          "elk.layered.layering.strategy" "INTERACTIVE"
          "elk.layered.nodePlacement.bk.fixedAlignment" "BALANCED"
          "elk.layered.feedbackEdges" true
          "elk.layered.considerModelOrder.crossingCounterPortInfluence" 0.5
          "elk.layered.crossingMinimization.semiInteractive" true
          "elk.layered.cycleBreaking.strategy" "DEPTH_FIRST"
          "elk.layered.nodePlacement.favorStraightEdges" true
          "elk.direction" (directions direction "DOWN")
          "elk.algorithm" "layered"
          "elk.hierarchyHandling" "INCLUDE_CHILDREN"
          "elk.edgeLabels.placement" "CENTER"
          "elk.padding" "[top=0,left=0,bottom=0,right=0]"
          "elk.layered.considerModelOrder.strategy" "NODES_AND_EDGES"
          "elk.layered.considerModelOrder.crossingCounterNodeInfluence" 0.5}))

(def ^:private label-line-height (layout/line-height 18))

(defn- label-height
  "The room a container's label takes. Original: j_e (measures the text in
  the shape font; here its lines at the default size)."
  [object]
  (if-let [lines (label-lines object)] (* label-line-height (count lines)) 0))

(defn- add-graph!
  "Adds the nodes and edges of `graph` to ELK node `parent`. Original: E_e."
  [^js parent {:keys [children edges]}]
  (doseq [{:keys [id width height object] sub :children} (sort-by :index children)]
    (if sub
      (let [top (+ 16 (max (label-height object) 16))
            node #js {:id id :children #js [] :edges #js []
                      :layoutOptions (clj->js (assoc spacing-options
                                                     "elk.padding" (str "[top=" top ",left=24,bottom=24,right=24]")))}]
        (.push (.-children parent) node)
        (add-graph! node sub))
      (.push (.-children parent) #js {:id id :width width :height height})))
  (doseq [{:keys [from to label width height id]} edges]
    (let [edge #js {:id (str id) :sources #js [from] :targets #js [to]}]
      (when (seq label)
        (set! (.-labels edge) #js [#js {:text (str/join "\n" label) :width (or width 0) :height (or height 0)}]))
      (.push (.-edges parent) edge))))

;; ---------------------------------------------------------------------------
;; Reading the result. Original: I_e, z_e and its helpers.

(defn- dist2 [a b] (let [dx (- (:x a) (:x b)) dy (- (:y a) (:y b))] (+ (* dx dx) (* dy dy))))
(defn- dist [a b] (js/Math.sqrt (dist2 a b)))

(defn- nearest-on-segment
  "The point of segment a-b nearest `p`. Original: yZa."
  [a b p]
  (let [d (dist2 a b)]
    (if (zero? d)
      a
      (let [t (-> (/ (+ (* (- (:x p) (:x a)) (- (:x b) (:x a))) (* (- (:y p) (:y a)) (- (:y b) (:y a)))) d)
                  (max 0) (min 1))]
        {:x (+ (:x a) (* t (- (:x b) (:x a)))) :y (+ (:y a) (* t (- (:y b) (:y a))))}))))

(defn- label-position
  "How far along the route (from the start, as a fraction of its length) the
  label's center is nearest. Original: v_e."
  [{:keys [x y width height]} start bends end]
  (let [center {:x (+ x (/ width 2)) :y (+ y (/ height 2))}
        {:keys [cum-len best-abs]}
        (reduce (fn [{:keys [cum-len best-dist best-abs]} [a b]]
                  (let [len (dist a b)
                        near (nearest-on-segment a b center)
                        d (dist2 center near)]
                    (if (< d best-dist)
                      {:cum-len (+ cum-len len) :best-dist d :best-abs (+ cum-len (dist a near))}
                      {:cum-len (+ cum-len len) :best-dist best-dist :best-abs best-abs})))
                {:cum-len 0 :best-dist ##Inf :best-abs 0}
                (partition 2 1 (concat [start] bends [end])))]
    (if (pos? cum-len) (/ best-abs cum-len) 0.5)))

(defn- nearest-side
  "The side of `rect` nearest `p`. Original: q_e."
  [{:keys [x y]} {rx :x ry :y :keys [width height]}]
  (let [top (js/Math.abs (- y ry)) bottom (js/Math.abs (- y (+ ry height)))
        left (js/Math.abs (- x rx)) right (js/Math.abs (- x (+ rx width)))
        m (min top bottom left right)]
    (cond (= top m) :top (= bottom m) :bottom (= left m) :left :else :right)))

(defn- side-rel
  "`p`'s place on `side` of `rect` as a connector end: just outside the
  middle of the side it leaves by. Original: r_e."
  [side {:keys [x y]} {rx :x ry :y :keys [width height]}]
  (let [fx (if (pos? width) (/ (- x rx) width) 0.5)
        fy (if (pos? height) (/ (- y ry) height) 0.5)]
    (case side
      :top {:rx fx :ry 0.49 :a :y}
      :bottom {:rx fx :ry 0.51 :a :y}
      :left {:rx 0.49 :ry fy :a :x}
      :right {:rx 0.51 :ry fy :a :x})))

(defn- keep-clear
  "A loop's bends at least 36 from the node. Original: z_e's r."
  [bends {nx :x ny :y :keys [width height]}]
  (mapv (fn [{:keys [x y] :as p}]
          (let [left (- nx x) right (- x (+ nx width)) above (- ny y) below (- y (+ ny height))]
            (cond (pos? left) (assoc p :x (- nx (max left 36)))
                  (pos? right) (assoc p :x (+ nx width (max right 36)))
                  (pos? above) (assoc p :y (- ny (max above 36)))
                  (pos? below) (assoc p :y (+ ny height (max below 36)))
                  :else p)))
        bends))

(defn- shift-pt [p {dx :x dy :y}] (-> p (update :x + dx) (update :y + dy)))

(defn- read-point [^js p] {:x (.-x p) :y (.-y p)})

(defn- route
  "`edge` with the route ELK found (its section, `off`set into place):
  :points (the bends), the ends' rels on the nodes in `nodes` (name -> rect)
  and the label's place along it. Edges ELK has no section for stay as are.
  Original: z_e."
  [^js js-edge off nodes {:keys [from to] :as edge}]
  (if-let [^js section (some-> js-edge .-sections (aget 0))]
    (let [start (shift-pt (read-point (.-startPoint section)) off)
          end (shift-pt (read-point (.-endPoint section)) off)
          bends (mapv #(shift-pt (read-point %) off) (or (.-bendPoints section) #js []))
          from-rect (nodes from) to-rect (nodes to)
          bends (if (and (= from to) from-rect (seq bends)) (keep-clear bends from-rect) bends)
          label (some-> js-edge .-labels (aget 0))
          label-rect (when label (shift-pt {:x (.-x label) :y (.-y label)} off))
          anchor (when label-rect
                   (label-position (assoc label-rect :width (.-width label) :height (.-height label))
                                   start bends end))]
      (cond-> (assoc edge :points bends)
        from-rect (assoc :from-rel (side-rel (nearest-side start from-rect) start from-rect))
        to-rect (assoc :to-rel (side-rel (nearest-side end to-rect) end to-rect))
        anchor (assoc :text-anchor {:rel anchor})))
    edge))

(defn- merge-level
  "Puts the ELK result for one level onto `graph`: each node's rect, in the
  board's coordinates (`off`set by the container's position), and each
  edge's route. Returns [graph' nodes] where nodes maps names to rects.
  Original: I_e."
  [{:keys [children edges] :as graph} ^js js-parent off]
  (let [js-nodes (into {} (map (fn [^js n] [(.-id n) n])) (array-seq (.-children js-parent)))
        [children nodes]
        (reduce (fn [[out nodes] {:keys [id] sub :children :as child}]
                  (if-let [^js n (js-nodes id)]
                    (let [r (shift-pt {:x (.-x n) :y (.-y n)} off)
                          r (assoc r :width (.-width n) :height (.-height n))
                          child (merge child r)]
                      (if sub
                        (let [[sub' sub-nodes] (merge-level sub n (select-keys r [:x :y]))]
                          [(conj out (assoc child :children sub')) (merge nodes {id r} sub-nodes)])
                        [(conj out child) (assoc nodes id r)]))
                    [(conj out child) nodes]))
                [[] {}] children)
        js-edges (into {} (map (fn [^js e] [(.-id e) e])) (array-seq (.-edges js-parent)))
        edges (mapv (fn [e] (if-let [js-edge (js-edges (str (:id e)))]
                              (route js-edge off nodes e)
                              (do (js/console.warn "Edge" (:from e) (:to e) "is not found in ELK result") e)))
                    edges)]
    [(assoc graph :children children :edges edges) nodes]))

(defn- map-graph
  "`graph` with `f` applied to each node and `g` to each edge, nested ones included."
  [graph f g]
  (-> graph
      (update :children (fn [cs] (mapv (fn [c] (let [c (f c)] (cond-> c (:children c) (update :children map-graph f g)))) cs)))
      (update :edges #(mapv g %))))

(defn- children-bounds [children]
  (rect/bounding-rect (keep #(when (:x %) (select-keys % [:x :y :width :height])) children)))

(defn layout
  "`graph` laid out by ELK and centered on `center` (rounded as the original
  does): the same graph with a rect on each node and a route on each edge,
  nil without nodes. With `snap` the positions of the nodes and the bends of
  the routes go to the nearest multiple of it (n0e). Original: J_e with q0e
  and m0e."
  [graph center & {:keys [snap]}]
  (when (seq (:children graph))
    (let [js-root #js {:id "root" :layoutOptions (clj->js (layout-options (:direction graph)))
                       :children #js [] :edges #js []}]
      (add-graph! js-root graph)
      (run-elk! js-root)
      (let [[laid _] (merge-level graph js-root {:x 0 :y 0})
            b (children-bounds (:children laid))
            delta {:x (js/Math.round (- (:x center) (+ (:x b) (/ (:width b) 2))))
                   :y (js/Math.round (- (:y center) (+ (:y b) (/ (:height b) 2))))}
            grid (fn [v] (if snap (* snap (js/Math.round (/ v snap))) v))
            snapped (fn [p] (-> p (update :x grid) (update :y grid)))
            shift (fn [n] (if (:x n) (snapped (shift-pt n delta)) n))
            laid (map-graph laid shift (fn [e] (cond-> e (:points e) (update :points (fn [ps] (mapv #(snapped (shift-pt % delta)) ps))))))]
        laid))))

;; ---------------------------------------------------------------------------
;; The connectors. Original: Y_e, Z_e, k0e.

(defn route-edges
  "The runs (:edges) of an elbow connector that leaves the rect `from-rect`
  by `from-rel`, passes `points` and enters `to-rect` by `to-rel`: an axis
  constraint per leg, in order. Original: Y_e."
  [from-rect to-rect from-rel to-rel points]
  (let [legs (map (fn [[p q]] (if (< (js/Math.abs (- (:x p) (:x q))) 0.1) {:x (:x p)} {:y (:y p)}))
                  (partition 2 1 points))
        at (fn [rect {:keys [rx ry]}] {:x (+ (:x rect) (* rx (:width rect))) :y (+ (:y rect) (* ry (:height rect)))})
        start (at from-rect from-rel) end (at to-rect to-rel)
        first-leg (if (= :y (:a from-rel)) {:x (:x start)} {:y (:y start)})
        last-leg (if (= :y (:a to-rel)) {:x (:x end)} {:y (:y end)})]
    (vec (dedupe (concat [first-leg] legs [last-leg])))))

(defn lay-out-connector
  "`connector` as an elbow one joining `from-rect` and `to-rect` (the nodes
  as laid out) along `edge`'s route; the ends keep the rels they have when
  `keep-from?`/`keep-to?`. Original: Z_e (via k0e)."
  [connector from-rect to-rect edge keep-from? keep-to?]
  (let [lower? (< (+ (:y to-rect) (/ (:height to-rect) 2)) (+ (:y from-rect) (/ (:height from-rect) 2)))
        loop? (= (get-in connector [:data :from-id]) (get-in connector [:data :to-id]))
        data (:data connector)
        from-rel (if keep-from?
                   (:from-rel data)
                   (or (:from-rel edge) {:rx 0.5 :ry (if (or lower? loop?) 0.25 0.5) :a :x}))
        to-rel (if keep-to?
                 (:to-rel data)
                 (or (:to-rel edge) {:rx 0.5 :ry (if (or lower? loop?) 0.75 0.5) :a :x}))]
    (update connector :data
            (fn [d]
              (-> d
                  (assoc :connector-type :elbow :from-rel from-rel :to-rel to-rel
                         :edges (route-edges from-rect to-rect from-rel to-rel (:points edge)))
                  (dissoc :from-internal? :to-internal?)
                  (cond-> (:text-anchor edge) (assoc :text-anchor (:text-anchor edge))))))))

(defn flatten-nodes
  "Every node of `graph`, nested ones included."
  [graph]
  (mapcat (fn [n] (cons n (when (:children n) (flatten-nodes (:children n))))) (:children graph)))

(defn flatten-edges
  "Every edge of `graph`, those of the containers last. Original: v0e."
  [graph]
  (concat (:edges graph) (mapcat (comp flatten-edges :children) (filter :children (:children graph)))))

(defn edge-key
  "Which of the connectors from one name to another an edge is, in order:
  \"from->to\" then \"from->to:1\"… Original: i0e."
  [edges]
  (first (reduce (fn [[out counts] e]
                   (let [k (str (:from e) "->" (:to e)) n (get counts k 0)]
                     [(conj out (assoc e :key (if (zero? n) k (str k ":" n)))) (assoc counts k (inc n))]))
                 [[] {}] edges)))

(defn direction-of
  "The flow the arrows of `connectors` mostly follow between `nodes`
  (:orientation/td by default). Original: V_e."
  [nodes connectors]
  (let [by-id (into {} (map (juxt :item-id identity)) nodes)
        arrow? #{:arrow :fork}
        votes (reduce (fn [votes c]
                        (let [from? (arrow? (get-in c [:data :from-endpoint]))
                              to? (arrow? (get-in c [:data :to-endpoint]))
                              way (cond (and to? (not from?)) :forward (and from? (not to?)) :reverse)
                              a (by-id (get-in c [:data :from-id])) b (by-id (get-in c [:data :to-id]))]
                          (if (and way a b)
                            (let [center (fn [o] (let [{:keys [x y width height]} (rect-of o)] {:x (+ x (/ width 2)) :y (+ y (/ height 2))}))
                                  [p q] (if (= way :forward) [(center a) (center b)] [(center b) (center a)])
                                  dx (- (:x q) (:x p)) dy (- (:y q) (:y p))]
                              (if (and (zero? dx) (zero? dy))
                                votes
                                (update votes (if (> (js/Math.abs dy) (js/Math.abs dx))
                                                (if (pos? dy) :orientation/td :orientation/bt)
                                                (if (pos? dx) :orientation/lr :orientation/rl))
                                        (fnil inc 0))))
                            votes)))
                      {} connectors)]
    (if (seq votes) (key (apply max-key val votes)) :orientation/td)))
