(ns board.connector.model
  "Connector geometry: routing an elbow (or straight) path between two
  points, trimming it at the attached objects, and rendering it with an arrow
  head. Original: board.connector.* (routing, trimming, the :connector
  renderer at main.js:447157).
  TODO(port): waypoints (:points), routing around obstacles, labels, curved
  connectors, the zero-* endpoints' clip masks and filled (:fill deco)
  endpoints."
  (:require [board.object.render :as render]
            [geom.paper :as paper]
            [theme.model.token :as token]))

(def ^:private gap 8)
(def ^:private corner-radius 15)
;; The original rounds corners with this truncated kappa (main.js:426801).
(def ^:private kappa 0.552284)
(def ^:private stroke-width 4)

(defn- fmt [n] (str (/ (js/Math.round (* n 100000)) 100000)))

(defn- sign [n] (cond (pos? n) 1 (neg? n) -1 :else 0))

(defn baseline
  "The elbow through `from` and `to`: straight when aligned, else
  horizontal-vertical-horizontal (or vertical-horizontal-vertical when the
  ends are further apart vertically), bending halfway. `axis` (the from end's
  :a, :x or :y) fixes which way the path leaves."
  ([from to] (baseline from to nil))
  ([{fx :x fy :y :as from} {tx :x ty :y :as to} axis]
   (cond
     (or (= fy ty) (= fx tx)) [from to]
     (if axis (= :x axis) (>= (js/Math.abs (- tx fx)) (js/Math.abs (- ty fy))))
     (let [mx (/ (+ fx tx) 2)] [from {:x mx :y fy} {:x mx :y ty} to])
     :else
     (let [my (/ (+ fy ty) 2)] [from {:x fx :y my} {:x tx :y my} to]))))

(defn- dir [a b] {:x (sign (- (:x b) (:x a))) :y (sign (- (:y b) (:y a)))})
(defn- seg-length [a b] (+ (js/Math.abs (- (:x b) (:x a))) (js/Math.abs (- (:y b) (:y a)))))

(defn- exit-point
  "Where the path leaves `rect` going from `p` toward `toward`, `gap` out."
  [p toward rect]
  (if-not rect
    p
    (let [{dx :x dy :y} (dir p toward)
          {:keys [x y width height]} rect]
      (cond
        (pos? dx) (assoc p :x (+ x width gap))
        (neg? dx) (assoc p :x (- x gap))
        (pos? dy) (assoc p :y (+ y height gap))
        (neg? dy) (assoc p :y (- y gap))
        :else p))))

(defn trim
  "The baseline with its ends moved to just outside the attached objects."
  [points from-rect to-rect]
  (let [n (count points)]
    (-> (vec points)
        (assoc 0 (exit-point (first points) (second points) from-rect))
        (assoc (dec n) (exit-point (last points) (nth points (- n 2)) to-rect)))))

(defn- corners
  "Rounded corners: [[before-corner after-corner d1 d2 r] …] for inner points."
  [base]
  (for [i (range 1 (dec (count base)))
        :let [a (nth base (dec i)) c (nth base i) b (nth base (inc i))
              r (min corner-radius (/ (seg-length a c) 2) (/ (seg-length c b) 2))
              d1 (dir a c) d2 (dir c b)]]
    {:p1 {:x (- (:x c) (* r (:x d1))) :y (- (:y c) (* r (:y d1)))}
     :p2 {:x (+ (:x c) (* r (:x d2))) :y (+ (:y c) (* r (:y d2)))}
     :d1 d1 :d2 d2 :r r}))

(defn- ->paper
  "Paper path through `points` with the baseline's corners rounded."
  [points base]
  (let [cs (corners points)
        pt (fn [{:keys [x y]}] [x y])]
    (paper/path (concat [(pt (first points))]
                        (mapcat (fn [{:keys [p1 p2 d1 d2 r]}]
                                  (let [k (* kappa r)]
                                    [[(pt p1) [0 0] [(js/parseFloat (fmt (* k (:x d1)))) (js/parseFloat (fmt (* k (:y d1))))]]
                                     [(pt p2) [(js/parseFloat (fmt (* -1 k (:x d2)))) (js/parseFloat (fmt (* -1 k (:y d2))))] [0 0]]]))
                                cs)
                        [(pt (last points))])
                false)))

(defn- move-by [p d n] {:x (+ (:x p) (* n (:x d))) :y (+ (:y p) (* n (:y d)))})

(defn- line-data
  "SVG path data of the drawn line: starts `start-trim` in and ends
  `end-trim` short."
  [points base start-trim end-trim]
  (let [cs (vec (corners points))
        start (move-by (first points) (dir (first points) (second points)) start-trim)
        end (let [n (count points)] (move-by (last points) (dir (nth points (- n 2)) (last points)) (- end-trim)))
        straight (fn [from to]
                   (let [dx (- (:x to) (:x from)) dy (- (:y to) (:y from))]
                     (cond (zero? dy) (str "h" (fmt dx)) (zero? dx) (str "v" (fmt dy)) :else (str "l" (fmt dx) "," (fmt dy)))))]
    (loop [cur start cs cs out (str "M" (fmt (:x start)) "," (fmt (:y start)))]
      (if-let [{:keys [p1 p2 d1 d2 r]} (first cs)]
        (let [k (* kappa r)
              c1 (str (fmt (* k (:x d1))) "," (fmt (* k (:y d1))))
              c2 (str (fmt (+ (* r (:x d1)) (* (- r k) (:x d2)))) "," (fmt (+ (* r (:y d1)) (* (- r k) (:y d2)))))
              e (str (fmt (- (:x p2) (:x p1))) "," (fmt (- (:y p2) (:y p1))))]
          (recur p2 (rest cs) (str out (straight cur p1) "c" c1 " " c2 " " e)))
        (str out (straight cur end))))))

(defn- edges
  "Each straight run of the baseline, with the path length at its end."
  [base]
  (second
   (reduce (fn [[len out] [a b]]
             (let [len (+ len (seg-length a b))]
               [len (conj out (if (= (:y a) (:y b))
                                {:y (:y a) :c true :offset len}
                                {:x (:x a) :c true :offset len}))]))
           [0 []]
           (partition 2 1 base))))

(defn- midpoint
  "The point halfway along `base`."
  [base]
  (let [total (reduce + (map (fn [[a b]] (seg-length a b)) (partition 2 1 base)))]
    (loop [[[a b] & more] (partition 2 1 base) left (/ total 2)]
      (let [l (seg-length a b)]
        (if (or (<= left l) (empty? more))
          (move-by a (dir a b) left)
          (recur more (- left l)))))))

(defn- rect-of [points]
  (let [xs (map :x points) ys (map :y points)
        x0 (apply min xs) y0 (apply min ys)
        half stroke-width]
    {:x (js/Math.floor (- x0 half)) :y (js/Math.floor (- y0 half))
     :width (js/Math.ceil (+ (- (apply max xs) x0) (* 2 half))) :height (js/Math.ceil (+ (- (apply max ys) y0) (* 2 half)))}))

(defn- unit [a b]
  (let [dx (- (:x b) (:x a)) dy (- (:y b) (:y a)) l (js/Math.hypot dx dy)]
    (if (zero? l) {:x 0 :y 0} {:x (/ dx l) :y (/ dy l)})))

(defn- straight-exit
  "Where the line from `p` (inside `rect`) toward `toward` crosses the rect's
  edge, `gap` further along."
  [p toward rect]
  (if-not rect
    p
    (let [{ux :x uy :y :as u} (unit p toward)
          {:keys [x y width height]} rect
          t (fn [v lo hi d] (cond (pos? d) (/ (- hi v) d) (neg? d) (/ (- lo v) d) :else js/Infinity))
          s (min (t (:x p) x (+ x width) ux) (t (:y p) y (+ y height) uy))]
      (if (or (and (zero? ux) (zero? uy)) (= s js/Infinity)) p (move-by p u (+ (max s 0) gap))))))

(defn- circle-path
  "A circle as paper.js's Path.Circle draws it (from the right, clockwise,
  with the full kappa). Original: Rpb."
  [x y r]
  (let [k (* r 0.5522847498307936)]
    (paper/path [[[(+ x r) y] [0 (- k)] [0 k]] [[x (+ y r)] [k 0] [(- k) 0]]
                 [[(- x r) y] [0 k] [0 (- k)]] [[x (- y r)] [(- k) 0] [k 0]]]
                true)))

;; ---------------------------------------------------------------------------
;; Endpoints. Original: dBd and the crow's feet (ZAd, $Ad, aBd, bBd).

(def ^:private crows-feet
  "Endpoints drawn as open strokes. Original: DAd."
  #{:one-one :one-many :zero-many :zero-one})

(defn- end-trim
  "How far the drawn line stops short of an end. Original: mBd."
  [endpoint]
  (if (or (nil? endpoint) (crows-feet endpoint)) 1 stroke-width))

(defn- r5 [n] (/ (js/Math.round (* n 100000)) 100000))

(defn- deg [{:keys [x y]}] (/ (* 180 (js/Math.atan2 y x)) js/Math.PI))

(defn- crows-foot
  "The strokes of a crow's foot at `end`, drawn along +x and turned to
  `into` (the direction into the line)."
  [kind {ex :x ey :y} into]
  (let [g (- ex 1) d ey
        line (fn [[x0 y0] [x1 y1]] (paper/path [[(+ g x0) (+ d y0)] [(+ g x1) (+ d y1)]] false))
        arc #(paper/arc-through [(+ g 2) (+ d 6)] [(+ g 7) d] [(+ g 2) (- d 6)])
        circle (fn [cx r] (circle-path (+ g cx) d r))
        parts (case kind
                :zero-one [(line [7 6] [7 -6]) (line [12 0] [2 0]) (circle 20 6)]
                :zero-many [(arc) (line [12 0] [2 0]) (circle 20 6)]
                :one-many [(line [14 6] [14 -6]) (arc) (line [12 0] [2 0])]
                :one-one [(line [14 6] [14 -6]) (line [7 6] [7 -6]) (line [12 0] [2 0])])]
    (paper/rotate (paper/compound parts) (deg into) ex ey)))

(defn- along [p u n] {:x (+ (:x p) (* n (:x u))) :y (+ (:y p) (* n (:y u)))})

(defn- endpoint-path
  "The path of endpoint `kind` at `end` (a point of the connector's path),
  `into` being the unit direction into the line."
  [kind end into]
  (case kind
    (:arrow :fork)
    (let [rot (fn [{:keys [x y]} a] (let [r (/ (* a js/Math.PI) 180) c (js/Math.cos r) s (js/Math.sin r)]
                                      {:x (- (* x c) (* y s)) :y (+ (* x s) (* y c))}))
          v {:x (* 9 (:x into)) :y (* 9 (:y into))}
          c (merge-with + end (rot v 38))
          k (merge-with + end (rot v -38))
          tri (paper/path [[(:x c) (:y c)] [(:x end) (:y end)] [(:x k) (:y k)]] true)]
      (if (= :arrow kind)
        tri
        (let [m {:x (- (/ (+ (:x c) (:x k)) 2) (:x end)) :y (- (/ (+ (:y c) (:y k)) 2) (:y end))}
              len (inc (js/Math.hypot (:x m) (:y m)))
              a (along end (unit {:x 0 :y 0} m) (/ len 2))]
          (paper/rotate tri 180 (:x a) (:y a)))))
    :circle
    (let [{:keys [x y]} (along end into 5)]
      (circle-path x y 5))
    :diamond
    (let [{:keys [x y]} (along end into 6)]
      (paper/rotate (paper/path [[(- x 6) y] [x (- y 6)] [(+ x 6) y] [x (+ y 6)]] true) (deg into) x y))
    (crows-foot kind end into)))

(defn- endpoint-points
  "The points of a crow's foot at an end (the connector's rect takes them in;
  other endpoints stay out of it)."
  [kind end into]
  (when (crows-feet kind)
    (let [p (endpoint-path kind end into)]
      (for [child (.-children p) seg (paper/segments-of child)
            :let [[x y] (if (number? (first seg)) seg (first seg))]]
        {:x x :y y}))))

(def ^:private zero-feet
  "Crow's feet with a circle, which the line is masked around. Original: EAd."
  #{:zero-one :zero-many})

(defn- clip-id [connector] (str "conn-clip-" (:item-id connector)))

(defn- clip-defs
  "The mask cutting the line under the circles of zero-* ends: the rect, with
  a 4px hole 19px into each such end. Original: the connector renderer's
  conn-clip defs and VAd."
  [connector rect ends]
  (let [{:keys [x y width height]} rect
        hole (fn [[kind end into]]
               (when (zero-feet kind)
                 (let [cx (+ (:x end) (* 19 (:x into))) cy (+ (:y end) (* 19 (:y into)))]
                   (str "M" cx "," cy " m-4,0 a4,4 0 1,0 8,0 a4,4 0 1,0 -8,0 Z"))))]
    [:defs [:clipPath {:id (clip-id connector)}
            [:path {:d (apply str "M" x "," y " H" (+ x width) " V" (+ y height) " H" x " Z " (keep hole ends))
                    :fill "black" :fill-rule "evenodd"}]]]))

(defn- endpoint-gfx
  "The drawn endpoint, or nil. Original: eBd."
  [kind end into tok col clip]
  (when kind
    (let [d (paper/path-data (endpoint-path kind end into) 5)]
      (if (crows-feet kind)
        [:path {:clip-path (when (zero-feet kind) clip) :d d :data-stroke tok :fill "rgba(0,0,0,0)" :stroke col
                :stroke-linecap :round :stroke-linejoin :round :stroke-width stroke-width}]
        [:path {:stroke col :fill col :stroke-linejoin :round :clip-path nil :data-fill tok
                :stroke-linecap :round :stroke-width 2 :d d :data-stroke tok}]))))

(defn- straight-line-data [[a b] start-trim end-trim]
  (let [u (unit a b) s (move-by a u start-trim) e (move-by b u (- end-trim))]
    (str "M" (fmt (:x s)) "," (fmt (:y s)) "l" (fmt (- (:x e) (:x s))) "," (fmt (- (:y e) (:y s))))))

(defn- ends-and-gfx
  "The rect and gfx of `connector` drawn along `trimmed` (line data
  `line-d`), with its endpoints. `into-from`/`into-to` give each end's
  direction into the line."
  [connector trimmed line-d into-from into-to tok col]
  (let [{:keys [from-endpoint to-endpoint]} (:data connector)
        from [from-endpoint (first trimmed) into-from]
        to [to-endpoint (last trimmed) into-to]
        rect (rect-of (concat trimmed (apply endpoint-points from) (apply endpoint-points to)))
        clip (when (some (comp zero-feet first) [from to]) (str "url(#" (clip-id connector) ")"))]
    {:rect rect
     :gfx [:g {} (when clip (clip-defs connector rect [from to]))
           [:path {:d line-d :fill :none :clip-path clip :stroke-linecap :round
                   :stroke-linejoin :round :stroke-width stroke-width :data-stroke tok :stroke col}]
           (endpoint-gfx from-endpoint (first trimmed) into-from tok col clip)
           (endpoint-gfx to-endpoint (last trimmed) into-to tok col clip)]}))

(defn- route-straight [connector from-rect to-rect theme]
  (let [{:keys [from-pos to-pos style from-endpoint to-endpoint]} (:data connector)
        base [from-pos to-pos]
        trimmed [(straight-exit from-pos to-pos from-rect) (straight-exit to-pos from-pos to-rect)]
        color (:color style :silver)
        tok (token/token-str :bg color)
        col (token/token->csscol :bg color theme :light)
        pts (fn [ps] (paper/path (map (fn [{:keys [x y]}] [(js/parseFloat (fmt x)) (js/parseFloat (fmt y))]) ps) false))]
    (update connector :data #(-> (merge % {:baseline-path (pts base)
                                           :untrimmed-path (pts base)
                                           :path (pts trimmed)
                                           :cont-path (pts trimmed)
                                           :text-anchor {:x (/ (+ (:x from-pos) (:x to-pos)) 2) :y (/ (+ (:y from-pos) (:y to-pos)) 2)}}
                                        (ends-and-gfx connector trimmed
                                                      (straight-line-data trimmed (end-trim from-endpoint) (end-trim to-endpoint))
                                                      (unit (first trimmed) (second trimmed))
                                                      (unit (second trimmed) (first trimmed)) tok col))
                                 (dissoc :edges)))))

(defn- route-elbow
  [connector from-rect to-rect theme]
  (let [{:keys [from-pos to-pos style from-rel from-endpoint to-endpoint]} (:data connector)
        ;; The bend sits halfway between where the line leaves each object.
        rough (baseline from-pos to-pos (:a from-rel))
        start (exit-point from-pos (second rough) from-rect)
        end (exit-point to-pos (nth rough (- (count rough) 2)) to-rect)
        ;; A middle run dragged into place stays there (a pinned edge, without :c).
        pin (let [e (second (:edges (:data connector)))] (when (and e (not (:c e))) e))
        [base pinned?] (if (= 4 (count rough))
                         (let [[a b c d] rough]
                           (if (= (:y a) (:y b))
                             (let [mx (or (:x pin) (/ (+ (:x start) (:x end)) 2))]
                               [[a (assoc b :x mx) (assoc c :x mx) d] (some? (:x pin))])
                             (let [my (or (:y pin) (/ (+ (:y start) (:y end)) 2))]
                               [[a (assoc b :y my) (assoc c :y my) d] (some? (:y pin))])))
                         [rough false])
        trimmed (trim base from-rect to-rect)
        n (count trimmed)
        color (:color style :silver)
        tok (token/token-str :bg color)
        col (token/token->csscol :bg color theme :light)
        pts (fn [ps] (paper/path (map (fn [{:keys [x y]}] [x y]) ps) false))]
    (update connector :data merge
            {:baseline-path (pts base)
             :untrimmed-path (->paper base base)
             :path (->paper trimmed base)
             :cont-path (->paper trimmed base)
             :edges (cond-> (edges base) pinned? (update 1 dissoc :c))
             :text-anchor (midpoint trimmed)}
            (ends-and-gfx connector trimmed (line-data trimmed base (end-trim from-endpoint) (end-trim to-endpoint))
                          (dir (first trimmed) (second trimmed))
                          (dir (last trimmed) (nth trimmed (- n 2))) tok col))))

(defn route
  "`connector` with its paths, rect and gfx computed from :from-pos/:to-pos
  and the attached objects' rects."
  [connector from-rect to-rect theme]
  (if (= :straight (get-in connector [:data :connector-type]))
    (route-straight connector from-rect to-rect theme)
    (route-elbow connector from-rect to-rect theme)))

(defn attached?
  "Whether `connector` is attached to object `id`."
  [connector id]
  (let [{:keys [from-id to-id]} (:data connector)]
    (or (= id from-id) (= id to-id))))

(defn end-pos
  "The position of an attached end: `rel` within `rect`."
  [rect {:keys [rx ry]}]
  {:x (+ (:x rect) (* rx (:width rect))) :y (+ (:y rect) (* ry (:height rect)))})

(defn reroute
  "Re-routes `connector` for its attached objects as they are now (`lookup`
  gives an object by id)."
  [connector lookup theme]
  (let [{:keys [from-id to-id from-rel to-rel]} (:data connector)
        from-rect (some-> (when from-id (lookup from-id)) :data :rect)
        to-rect (some-> (when to-id (lookup to-id)) :data :rect)
        c (cond-> connector
            (and from-rect from-rel) (assoc-in [:data :from-pos] (end-pos from-rect from-rel))
            (and to-rect to-rel) (assoc-in [:data :to-pos] (end-pos to-rect to-rel)))]
    (route c from-rect to-rect theme)))

(defmethod render/render-object :connector [object {:keys [theme lookup]}]
  (if lookup (reroute object lookup theme) object))
