(ns board.clipboard.apps.figma.geometry
  "The vector networks FigJam keeps in blobs, as far as its connectors need them: where a connector's
  line starts and ends, and the points a curved one passes through. A network is 12 bytes (the number
  of vertices, of edges and a zero), 12 bytes a vertex (style, x, y) and 28 an edge (style, from, out
  handle, in handle, to). The line of a pen or highlighter drawing is a vector network too: the points
  of its path and the handles they have. Original: p5f, q5f, r5f, s5f, t5f, u5f, T5f, U5f, V5f, Z5f
  and a6f (main.js:269877-270336)."
  (:require [board.clipboard.apps.figma.kiwi :as kiwi]
            [geom.rect :as rect]))

(def ^:private finite? rect/finite-number?)

(defn- sane? [x] (and (finite? x) (<= (js/Math.abs x) 1e7)))

(defn- point? [{:keys [x y]}] (and (sane? x) (sane? y)))

(defn network
  "{:view :nv :ne} of blob number `idx` of `blobs` (JS objects with `bytes`), nil when it is not a
  vector network. Original: p5f."
  [blobs idx]
  (let [^js bytes (when (and (js/Number.isInteger idx) (>= idx 0) (some? blobs)) (some-> (aget blobs idx) .-bytes))]
    (when (and (instance? js/Uint8Array bytes) (>= (.-byteLength bytes) 12))
      (let [view (js/DataView. (.-buffer bytes) (.-byteOffset bytes) (.-byteLength bytes))
            nv (.getUint32 view 0 true)
            ne (.getUint32 view 4 true)]
        (when (and (zero? (.getUint32 view 8 true)) (= (.-byteLength bytes) (+ 12 (* nv 12) (* ne 28))))
          {:view view :nv nv :ne ne})))))

(defn- vertex [^js view i]
  (let [at (+ 12 (* i 12))]
    {:style (.getUint32 view at true) :x (.getFloat32 view (+ at 4) true) :y (.getFloat32 view (+ at 8) true)}))

(defn- edge [^js view nv j]
  (let [at (+ 12 (* nv 12) (* j 28))
        at-point (fn [k] {:x (.getFloat32 view (+ at k) true) :y (.getFloat32 view (+ at k 4) true)})]
    {:style (.getUint32 view at true) :a (.getUint32 view (+ at 4) true) :b (.getUint32 view (+ at 16) true)
     :out (at-point 8) :in (at-point 20)}))

(defn- override
  "The override of node `n` (a map) that holds its vector data: the one for the node itself. Original: s5f."
  [n]
  (some (fn [o]
          (let [g (get-in o [:guidPath :guids])]
            (when (and (sequential? g) (= 1 (count g)) (= 4e7 (:sessionID (first g))) (= 0 (:localID (first g)))) o)))
        (get-in n [:derivedImmutableFrameData :overrides])))

(defn- bezier-points
  "Points a quarter, half and three quarters along the curve from `a` to `b` with handles `out` and
  `in`. Original: t5f."
  [a b out in]
  (mapv (fn [t]
          (let [c (- 1 t)
                at (fn [k] (+ (* c c c (k a)) (* 3 c c t (+ (k a) (k out))) (* 3 c t t (+ (k b) (k in))) (* t t t (k b))))]
            {:x (at :x) :y (at :y)}))
        [0.25 0.5 0.75]))

(defn connector-geometry
  "{:start :end :points} (in the connector's own space turned by its transform) of connector node `n`
  (a map, `blobs` the message's), nil when its line can't be read. Original: u5f."
  [n blobs]
  (when (= "CONNECTOR" (:type n))
    (let [o (override n)
          curved? (= "CURVED" (:connectorLineStyle n))
          {:keys [view nv ne]} (network blobs (get-in o [:vectorData :vectorNetworkBlob]))]
      (when (and view (<= 2 nv 1024) (<= ne 1024) (not (and curved? (> ne 16))))
        (let [t (:transform o)
              [r s v y b c] (if t (map #(get t %) [:m00 :m10 :m01 :m11 :m02 :m12]) [1 0 0 1 0 0])
              place (fn [p] (let [{px :x py :y} p] {:x (+ (* r px) (* v py) b) :y (+ (* s px) (* y py) c)}))
              vertices (mapv #(vertex view %) (range nv))
              table (get-in o [:vectorData :styleOverrideTable])
              table (if (sequential? table) table [])
              caps (into {} (map (fn [e] [(:styleID e) (:strokeCap e)])) table)
              edges (mapv #(edge view nv %) (range ne))]
          (when (and (every? finite? [r s v y b c]) (every? point? vertices) (<= (count table) 1024) (= (count caps) (count table))
                     (every? (fn [{:keys [a b out in]}] (and (< a nv) (< b nv) (point? out) (point? in))) edges))
            (let [incoming (frequencies (map :b edges))
                  outgoing (frequencies (map :a edges))
                  points (if curved?
                           (vec (mapcat (fn [{:keys [a b out in]}] (map place (bezier-points (vertices a) (vertices b) out in))) edges))
                           [])
                  ends (fn [from to cap]
                         (vec (keep-indexed (fn [i vx]
                                              (when (and (= from (get incoming i 0)) (= to (get outgoing i 0))
                                                         (string? cap) (= cap (get caps (:style vx))))
                                                vx))
                                            vertices)))
                  start (ends 0 1 (:connectorStartCap n))
                  end (ends 1 0 (:connectorEndCap n))]
              (when (and (= 1 (count start)) (= 1 (count end)))
                (let [g {:start (place (first start)) :end (place (first end)) :points points}]
                  (when (every? point? (concat [(:start g) (:end g)] points)) g))))))))))

;; ---------------------------------------------------------------------------
;; Pen and highlighter drawings

(defn- shows?
  "Whether paint `p` is seen. Original: R5f."
  [p]
  (and (not= false (:visible p)) (not= 0 (:opacity p)) (not= 0 (get-in p [:color :a]))))

(defn- fraction? [v] (or (nil? v) (and (finite? v) (< 0 v) (<= v 1))))

(defn- truthy? [v] (not (or (nil? v) (false? v) (= 0 v) (= "" v))))

(defn- plain-stroke?
  "Whether node `n` is drawn with one solid stroke and nothing else a pen or a highlighter does not
  have. Original: T5f."
  [n]
  (let [strokes (filter shows? (or (:strokePaints n) []))
        c (first strokes)
        d (:color c)
        w (:strokeWeight n)
        blend (:blendMode n)
        not-blended? (fn [b] (not (and b (not= "NORMAL" b))))]
    (boolean
     (and (fraction? (:opacity n))
          (not-any? shows? (or (:fillPaints n) []))
          (= 1 (count strokes))
          (= "SOLID" (:type c))
          (fraction? (:opacity c))
          (every? #(let [v (get d %)] (and (finite? v) (<= 0 v 1))) [:r :g :b :a])
          (not-blended? (:blendMode c))
          (finite? w) (< 0 w) (<= w 1e6)
          (case (:type n)
            "VECTOR" (and (= 1 (or (:opacity n) 1)) (= 1 (or (:opacity c) 1)) (= 1 (:a d)) (not-blended? blend)
                          (= "ROUND" (:strokeCap n)) (= "ROUND" (:strokeJoin n)))
            "HIGHLIGHT" (and (= "HIGHLIGHT" (:strokeCap n)) (or (nil? blend) (contains? #{"NORMAL" "LINEAR_BURN"} blend)))
            false)
          (not (and (truthy? (:strokeAlign n)) (not= "CENTER" (:strokeAlign n))))
          (not-any? #(truthy? (get n %)) [:brushType :strokeBrushGuid :dynamicStrokeSettings :scatterStrokeSettings :stretchStrokeSettings])
          (zero? (count (:dashPattern n)))
          (zero? (count (:variableWidthPoints n)))))))

(defn- scales
  "[x y] the vertices of the network of node `n` are scaled by to fit its size, nil when that can't be said.
  Original: U5f."
  [n vd]
  (let [one (fn [axis]
              (let [g (get-in n [:size axis]) d (get-in vd [:normalizedSize axis])]
                (when (and (every? #(and (finite? %) (<= 0 % 1e6)) [g d]) (not (and (zero? d) (not (zero? g)))))
                  (if (zero? d) 1 (/ g d)))))
        v [(one :x) (one :y)]]
    (when (every? some? v) v)))

(defn- style-ids
  "The set of the ids of the styles in `table`, nil when one has a bad id or says more than its id and how
  its handles mirror. Original: V5f."
  [table]
  (reduce (fn [ids e]
            (let [id (:styleID e)]
              (if (and (js/Number.isInteger id) (>= id 0) (not (contains? ids id)) (every? #{:styleID :handleMirroring} (keys e)))
                (conj ids id)
                (reduced nil))))
          #{} table))

(defn- path-through
  "The segments {:point :handle-in :handle-out} of the single line the `edges` make through `points`, nil
  when they make none (a vertex with two edges out or in, a fork, a loop). Original: Z5f."
  [points edges]
  (let [n (count points)
        state (reduce (fn [acc {:keys [a b out in]}]
                        (if (and (< a n) (< b n) (not= a b) (not (contains? (:next acc) a)) (not (contains? (:ends acc) b)))
                          (-> acc (assoc-in [:next a] b) (update :ends conj b)
                              (assoc-in [:handles a :out] out) (assoc-in [:handles b :in] in))
                          (reduced nil)))
                      {:next {} :ends #{} :handles {}} edges)
        starts (when state (remove (:ends state) (range n)))]
    (when (= 1 (count starts))
      (let [order (take (inc n) (take-while some? (iterate (:next state) (first starts))))]
        (when (and (= n (count order)) (apply distinct? order))
          (mapv (fn [i] {:point (nth points i)
                         :handle-in (get-in state [:handles i :in] {:x 0 :y 0})
                         :handle-out (get-in state [:handles i :out] {:x 0 :y 0})})
                order))))))

(defn freehand-geometry
  "{:segments [{:point :handle-in :handle-out}]} (in the drawing's own space) of the pen or highlighter
  drawing `node` (a JS object of the message, `blobs` the message's), nil when it can't be read.
  `budget`: a volatile of the vertices all the drawings of the message may have in all. Original: a6f."
  [^js node blobs budget]
  (let [n (js->clj node :keywordize-keys true)]
    (when (and (contains? #{"VECTOR" "HIGHLIGHT"} (:type n)) (plain-stroke? n))
      (let [vd (:vectorData n)
            {:keys [view nv ne]} (network blobs (:vectorNetworkBlob vd))]
        (when (and view (<= 1 nv 4096) (= ne (dec nv)))
          (when (> nv @budget) (kiwi/reject! :too-large))
          (vswap! budget - nv)
          (when-let [[sx sy] (scales n vd)]
            (let [table (or (:styleOverrideTable vd) [])
                  ids (when (<= (count table) nv) (style-ids table))
                  ok? (fn [style] (or (zero? style) (contains? ids style)))
                  scale (fn [{:keys [x y]}] {:x (* x sx) :y (* y sy)})]
              (when ids
                (let [vertices (mapv #(let [v (vertex view %)] {:style (:style v) :point (scale v)}) (range nv))
                      edges (mapv #(let [e (edge view nv %)] (assoc e :out (scale (:out e)) :in (scale (:in e)))) (range ne))]
                  (when (and (every? #(and (ok? (:style %)) (point? (:point %))) vertices)
                             (every? #(and (ok? (:style %)) (point? (:out %)) (point? (:in %))) edges))
                    (when-let [segments (path-through (mapv :point vertices) edges)]
                      {:segments segments})))))))))))
