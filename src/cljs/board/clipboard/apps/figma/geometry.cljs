(ns board.clipboard.apps.figma.geometry
  "The vector networks FigJam keeps in blobs, as far as its connectors need them: where a connector's
  line starts and ends, and the points a curved one passes through. A network is 12 bytes (the number
  of vertices, of edges and a zero), 12 bytes a vertex (style, x, y) and 28 an edge (style, from, out
  handle, in handle, to). Original: p5f, q5f, r5f, s5f, t5f, u5f (main.js:269877-269993)."
  (:require [geom.rect :as rect]))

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
