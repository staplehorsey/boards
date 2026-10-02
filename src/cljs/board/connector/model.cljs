(ns board.connector.model
  "Connector geometry: routing an elbow (or straight) path between two
  points, trimming it at the attached objects, and rendering it with an arrow
  head. Original: board.connector.* (routing, trimming, the :connector
  renderer at main.js:447157).
  TODO(port): waypoints (:points), routing around
  obstacles, endpoints other than :arrow, labels, curved connectors."
  (:require [board.object.render :as render]
            [geom.paper :as paper]
            [theme.model.token :as token]))

(def ^:private gap 8)
(def ^:private corner-radius 15)
;; The original rounds corners with this truncated kappa (main.js:426801).
(def ^:private kappa 0.552284)
(def ^:private stroke-width 4)
;; Arrow heads: two 9px sides at 38° to the line.
(def ^:private arrow-length (* 9 (js/Math.cos (/ (* 38 js/Math.PI) 180))))
(def ^:private arrow-half-width (* 9 (js/Math.sin (/ (* 38 js/Math.PI) 180))))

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
  (let [cs (corners base)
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
  "SVG path data of the drawn line: starts 1px in, ends `end-trim` short."
  [points base end-trim]
  (let [cs (vec (corners base))
        start (move-by (first points) (dir (first points) (second points)) 1)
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

(defn- arrow-data
  "The arrow head at the end of `points`."
  [points]
  (let [n (count points)
        tip (last points)
        u (dir (nth points (- n 2)) tip)
        nrm {:x (:y u) :y (- (:x u))}
        base (move-by tip u (- arrow-length))
        a (move-by base nrm arrow-half-width)
        b (move-by base nrm (- arrow-half-width))]
    (str "M" (fmt (:x a)) "," (fmt (:y a))
         "l" (fmt (- (:x tip) (:x a))) "," (fmt (- (:y tip) (:y a)))
         "l" (fmt (- (:x b) (:x tip))) "," (fmt (- (:y b) (:y tip))) "z")))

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

(defn- straight-line-data [[a b]]
  (let [u (unit a b) s (move-by a u 1) e (move-by b u -4)]
    (str "M" (fmt (:x s)) "," (fmt (:y s)) "l" (fmt (- (:x e) (:x s))) "," (fmt (- (:y e) (:y s))))))

(defn- straight-arrow-data [[a tip]]
  (let [u (unit a tip)
        nrm {:x (:y u) :y (- (:x u))}
        base (move-by tip u (- arrow-length))
        p (move-by base nrm arrow-half-width)
        q (move-by base nrm (- arrow-half-width))]
    (str "M" (fmt (:x p)) "," (fmt (:y p)) "l" (fmt (- (:x tip) (:x p))) "," (fmt (- (:y tip) (:y p)))
         "l" (fmt (- (:x q) (:x tip))) "," (fmt (- (:y q) (:y tip))) "z")))

(defn- route-straight [connector from-rect to-rect theme]
  (let [{:keys [from-pos to-pos style]} (:data connector)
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
                                           :text-anchor {:x (/ (+ (:x from-pos) (:x to-pos)) 2) :y (/ (+ (:y from-pos) (:y to-pos)) 2)}
                                           :rect (rect-of trimmed)
                                           :gfx [:g {} nil
                                                 [:path {:d (straight-line-data trimmed) :fill :none :clip-path nil :stroke-linecap :round
                                                         :stroke-linejoin :round :stroke-width stroke-width :data-stroke tok :stroke col}]
                                                 nil
                                                 [:path {:stroke col :fill col :stroke-linejoin :round :clip-path nil :data-fill tok
                                                         :stroke-linecap :round :stroke-width 2 :d (straight-arrow-data trimmed) :data-stroke tok}]]})
                                 (dissoc :edges)))))

(defn- route-elbow
  [connector from-rect to-rect theme]
  (let [{:keys [from-pos to-pos style from-rel]} (:data connector)
        ;; The bend sits halfway between where the line leaves each object.
        rough (baseline from-pos to-pos (:a from-rel))
        start (exit-point from-pos (second rough) from-rect)
        end (exit-point to-pos (nth rough (- (count rough) 2)) to-rect)
        base (if (= 4 (count rough))
               (let [[a b c d] rough]
                 (if (= (:y a) (:y b))
                   (let [mx (/ (+ (:x start) (:x end)) 2)] [a (assoc b :x mx) (assoc c :x mx) d])
                   (let [my (/ (+ (:y start) (:y end)) 2)] [a (assoc b :y my) (assoc c :y my) d])))
               rough)
        trimmed (trim base from-rect to-rect)
        color (:color style :silver)
        tok (token/token-str :bg color)
        col (token/token->csscol :bg color theme :light)
        pts (fn [ps] (paper/path (map (fn [{:keys [x y]}] [x y]) ps) false))]
    (update connector :data merge
            {:baseline-path (pts base)
             :untrimmed-path (->paper base base)
             :path (->paper trimmed base)
             :cont-path (->paper trimmed base)
             :edges (edges base)
             :text-anchor (midpoint trimmed)
             :rect (rect-of trimmed)
             :gfx [:g {} nil
                   [:path {:d (line-data trimmed base 4) :fill :none :clip-path nil :stroke-linecap :round
                           :stroke-linejoin :round :stroke-width stroke-width :data-stroke tok :stroke col}]
                   nil
                   [:path {:stroke col :fill col :stroke-linejoin :round :clip-path nil :data-fill tok
                           :stroke-linecap :round :stroke-width 2 :d (arrow-data trimmed) :data-stroke tok}]]})))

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
