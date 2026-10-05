(ns board.connector.model
  "Connector geometry: routing an elbow path, or a straight line (a smooth
  curve through its waypoints, :points), between two points, trimming it at
  the attached objects' outlines, and rendering it with its endpoints and
  label. Original: board.connector.* (routing, trimming, the :connector
  renderer at main.js:447157); paths go through the bundled Unipath library
  (geom/unipath.js).
  TODO(port): the elbow router (zDd: sides chosen from the ends' rels,
  routing around obstacles, waypoints and pinned runs beyond the middle
  one), filled (:fill deco) connectors and their endpoints."
  (:require ["/geom/unipath.js" :as unipath]
            [board.object.model.move :as move-model]
            [board.object.render :as render]
            [board.text.layout :as layout]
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
  "Where the path leaves `rect` going from `p` toward `toward`, `gap` (by
  default) out."
  ([p toward rect] (exit-point p toward rect gap))
  ([p toward rect gap]
   (if-not rect
     p
     (let [{dx :x dy :y} (dir p toward)
           {:keys [x y width height]} rect]
       (cond
         (pos? dx) (assoc p :x (+ x width gap))
         (neg? dx) (assoc p :x (- x gap))
         (pos? dy) (assoc p :y (+ y height gap))
         (neg? dy) (assoc p :y (- y gap))
         :else p)))))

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
                     ;; Trimming drops runs of no length (Bob).
                     (cond (and (zero? dx) (zero? dy)) "" (zero? dy) (str "h" (fmt dx)) (zero? dx) (str "v" (fmt dy))
                           :else (str "l" (fmt dx) "," (fmt dy)))))]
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

(defn- unit [a b]
  (let [dx (- (:x b) (:x a)) dy (- (:y b) (:y a)) l (js/Math.hypot dx dy)]
    (if (zero? l) {:x 0 :y 0} {:x (/ dx l) :y (/ dy l)})))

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
  `into` being the unit direction into the line and `at` the point a length
  along it. Original: dBd."
  [kind {:keys [end into at]}]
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
    (let [{:keys [x y]} (at 5)]
      (circle-path x y 5))
    :diamond
    (let [{:keys [x y]} (at 6)]
      (paper/rotate (paper/path [[(- x 6) y] [x (- y 6)] [(+ x 6) y] [x (+ y 6)]] true) (deg into) x y))
    (crows-foot kind end into)))

(defn- up->paper
  "Unipath `u` as a stored path, numbers rounded to 5 decimals. Original:
  toPaperJSON (Bpb)."
  [u]
  (paper/from-json (js/JSON.stringify (unipath/toPaperJSON u 5))))

(defn- paper->up [p] (unipath/fromPaperJSON (js/JSON.parse (paper/->json p))))

(defn- ->pt [^js p] (when p {:x (.-x p) :y (.-y p)}))

(defn- bounds [^js u] (let [b (.-bounds u)] {:x (.-x b) :y (.-y b) :width (.-width b) :height (.-height b)}))

(defn- curve-end
  "An end of the line: where `curve` starts, the unit direction into the
  line there, and a fn giving the point a length along the curve. Original:
  UAd and pqb."
  [^js curve]
  (when curve
    {:end (->pt (.getPointAt curve 0))
     :into (->pt (.getTangentAt curve 0))
     :at #(->pt (.getPointAt curve %))}))

(defn- endpoint-bounds
  "The bounds of a crow's foot at an end (the connector's rect takes them in;
  other endpoints stay out of it). Original: uBd."
  [kind info]
  (when (and info (crows-feet kind))
    (bounds (paper->up (endpoint-path kind info)))))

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
        hole (fn [[kind {:keys [end into]}]]
               (when (zero-feet kind)
                 (let [cx (+ (:x end) (* 19 (:x into))) cy (+ (:y end) (* 19 (:y into)))]
                   (str "M" cx "," cy " m-4,0 a4,4 0 1,0 8,0 a4,4 0 1,0 -8,0 Z"))))]
    [:defs [:clipPath {:id (clip-id connector)}
            [:path {:d (apply str "M" x "," y " H" (+ x width) " V" (+ y height) " H" x " Z " (keep hole ends))
                    :fill "black" :fill-rule "evenodd"}]]]))

(defn- endpoint-gfx
  "The drawn endpoint, or nil. Original: eBd."
  [kind info tok col clip]
  (when (and kind info)
    (let [d (paper/path-data (endpoint-path kind info) 5)]
      (if (crows-feet kind)
        [:path {:clip-path (when (zero-feet kind) clip) :d d :data-stroke tok :fill "rgba(0,0,0,0)" :stroke col
                :stroke-linecap :round :stroke-linejoin :round :stroke-width stroke-width}]
        [:path {:stroke col :fill col :stroke-linejoin :round :clip-path nil :data-fill tok
                :stroke-linecap :round :stroke-width 2 :d d :data-stroke tok}]))))

(defn- grown-rect
  "`bounds` grown by the stroke and rounded out to whole units. Original:
  fBd with $W.xq and Sq."
  [{:keys [x y width height]}]
  {:x (js/Math.floor (- x stroke-width)) :y (js/Math.floor (- y stroke-width))
   :width (js/Math.ceil (+ width (* 2 stroke-width))) :height (js/Math.ceil (+ height (* 2 stroke-width)))})

(defn- union-bounds [a b]
  (if-not b
    a
    (let [x (min (:x a) (:x b)) y (min (:y a) (:y b))]
      {:x x :y y
       :width (- (max (+ (:x a) (:width a)) (+ (:x b) (:width b))) x)
       :height (- (max (+ (:y a) (:height a)) (+ (:y b) (:height b))) y)})))

(defn- points-bounds [points]
  (let [xs (map :x points) ys (map :y points) x0 (apply min xs) y0 (apply min ys)]
    {:x x0 :y y0 :width (- (apply max xs) x0) :height (- (apply max ys) y0)}))

(defn- ends-and-gfx
  "The rect and gfx of `connector` drawn within `line-bounds` (line data
  `line-d`), with its endpoints at `from`/`to` (curve-end's results) and its
  label (`label`'s result), if any."
  [connector line-bounds line-d from to tok col & [{:keys [text-rect content]}]]
  (let [{:keys [from-endpoint to-endpoint]} (:data connector)
        rect (grown-rect (-> line-bounds
                             (union-bounds (endpoint-bounds from-endpoint from))
                             (union-bounds (endpoint-bounds to-endpoint to))
                             (union-bounds text-rect)))
        clip (when (some zero-feet [from-endpoint to-endpoint]) (str "url(#" (clip-id connector) ")"))]
    {:rect rect
     :gfx (cond-> [:g {} (when clip (clip-defs connector rect [[from-endpoint from] [to-endpoint to]]))
                   [:path {:d line-d :fill :none :clip-path clip :stroke-linecap :round
                           :stroke-linejoin :round :stroke-width stroke-width :data-stroke tok :stroke col}]
                   (endpoint-gfx from-endpoint from tok col clip)
                   (endpoint-gfx to-endpoint to tok col clip)]
            content (conj content))}))

;; ---------------------------------------------------------------------------
;; The label. Original: tBd.

(def ^:private label-font-size 18)

(def ^:private label-padding
  "Room kept clear around the label. Original: O6b."
  {:left 4 :top 2 :right 4 :bottom 2})

(defn- in-rect? [{:keys [x y width height]} {px :x py :y}]
  (and (<= x px (+ x width)) (<= y py (+ y height))))

(defn- without-rect
  "`path` without its parts inside `rect`. Original: wAd with uAd."
  [^js path rect]
  (let [len (.-length path)
        offsets (concat [0] (distinct (map #(.-pathOffset ^js %) (.getIntersections path (unipath/Unipath.rectangle (clj->js rect)))))
                        [len])
        inside (sort-by first (filter (fn [[a b]] (and (> b a) (in-rect? rect (->pt (.getPointAt path (/ (+ a b) 2))))))
                                      (partition 2 1 offsets)))
        kept (second (reduce (fn [[k out] [m g]] [(max k g) (if (> m k) (conj out [k m]) out)])
                             [0 []] (concat inside [[len len]])))]
    (cond (empty? inside) path
          (= 1 (count kept)) (let [[a b] (first kept)] (.slice path a b))
          :else (apply unipath/Unipath.compound (map (fn [[a b]] (.slice path a b)) kept)))))

(defn- label
  "The label of `connector` along `path` (the trimmed, continuous path):
  its rect around the text anchor, the path with the line cut around it,
  and its text gfx; nil without text. When the cut leaves only stubs, the
  label goes beside the path, which stays whole.
  TODO(port): sibling connectors' labels (K$c), :bg-deco backgrounds (lBd)."
  [connector ^js path theme]
  (when (render/has-text? connector)
    (let [{ax :x ay :y} (get-in connector [:data :text-anchor])
          color (get-in connector [:data :style :color] :silver)
          laid (render/lay-out connector label-font-size nil)
          lines (mapcat second laid)
          w (layout/text-width lines)
          h (* (layout/line-height label-font-size) (count lines))
          r {:x (- ax (/ w 2)) :y (- ay (/ h 2)) :width w :height h}
          {:keys [left top right bottom]} label-padding
          split (without-rect path {:x (- (:x r) left) :y (- (:y r) top)
                                    :width (+ w left right) :height (+ h top bottom)})
          parts (.subpaths ^js split)
          stub? #(< (.-length ^js %) 10)
          [r path] (if (and (stub? (first parts)) (stub? (last parts)))
                     (let [b (bounds path)]
                       [(if (< (:height b) (:width b))
                          (assoc r :x (- (+ (:x b) (/ (:width b) 2)) (/ w 2)) :y (- (:y b) h 10))
                          (assoc r :x (+ (:x b) (:width b) 10) :y (- (+ (:y b) (/ (:height b) 2)) (/ h 2))))
                        path])
                     [r split])]
      {:text-rect r
       :path path
       :content (render/text-gfx laid (:y r) label-font-size
                                 (fn [line] (+ (:x r) (/ (- w (:width line)) 2)))
                                 [(token/token-str :text color) (token/token->csscol :text color theme :light)])})))

;; ---------------------------------------------------------------------------
;; Trimming at the attached objects. Original: SAd and its helpers.

(defn- outline
  "The outline a connector is trimmed at. Original: ADc."
  [object]
  (let [{:keys [outline-path outline-rect path rect]} (:data object)]
    (cond outline-path (paper->up outline-path)
          outline-rect (unipath/Unipath.rectangle (clj->js outline-rect))
          path (paper->up path)
          :else (unipath/Unipath.rectangle (clj->js rect)))))

(defn- near-edge?
  "Whether the end at `rel` of `object` lies within 12 of its edges.
  Original: W6b."
  [object {:keys [rx ry]}]
  (when-let [{:keys [x y width height]} (get-in object [:data :rect])]
    (let [px (+ x (* rx width)) py (+ y (* ry height))]
      (or (< (js/Math.abs (- (js/Math.abs (- py (+ y (/ height 2)))) (/ height 2))) 12)
          (< (js/Math.abs (- (js/Math.abs (- px (+ x (/ width 2)))) (/ width 2))) 12)))))

(defn- trim-at?
  "Whether the end at `object` (at `rel`) stops at its outline: not when the
  other end's object sits inside it, and for images and frames only when
  the end is near their edge. Original: trim-connector? (RAd).
  TODO(port): attachments' and links' own rules."
  [object other rel]
  (boolean
   (and object
        (not (and (:item-id object)
                  (= (get-in other [:data :parent-object-id]) (:item-id object))))
        (if (#{:image :frame} (get-in object [:data :object-type]))
          (near-edge? object rel)
          true))))

(defn- crossings
  "The offsets along `path` where it crosses `object`'s outline, both moved
  so the object's center is the origin. Original: PAd."
  [^js path object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        dx (- (+ x (/ width 2))) dy (- (+ y (/ height 2)))
        p (.translate path dx dy)
        o (.translate (outline object) dx dy)]
    {:offsets (vec (distinct (map #(.-pathOffset ^js %) (.getIntersections p o)))) :path p :outline o}))

(defn- first-exit
  "Of the crossing `offsets`, from index `i` stepping by `step`, the first
  after which the path stays outside. Original: QAd."
  [offsets ^js path ^js outline i step]
  (loop [i i]
    (let [next (get offsets (+ i step))]
      (if (and next (.contains outline (.getPointAt path (/ (+ (offsets i) next) 2))))
        (recur (+ i step))
        (offsets i)))))

(def ^:private endpoint-room
  "Endpoints' room on the line. Original: JAd."
  {:arrow 8})

(defn- trim-path
  "`path` cut back to where it leaves the attached objects, `gap` out, keeping
  room for the endpoints. Original: SAd."
  [^js path connector from-object to-object]
  (let [{:keys [from-rel to-rel from-endpoint to-endpoint]} (:data connector)
        len (.-length path)
        start (if (trim-at? from-object to-object from-rel)
                (let [{:keys [offsets path outline]} (crossings path from-object)]
                  (if (and (seq offsets) (not (:locked? from-rel)))
                    (+ (first-exit offsets path outline 0 1) gap)
                    gap))
                0)
        end (if (trim-at? to-object from-object to-rel)
              (let [{:keys [offsets path outline]} (crossings path to-object)]
                (if (and (seq offsets) (not (:locked? to-rel)))
                  (- (first-exit offsets path outline (dec (count offsets)) -1) gap)
                  (- len gap)))
              len)
        room (+ 4 (get endpoint-room from-endpoint 0) (get endpoint-room to-endpoint 0))
        cut (fn [a b] (.trim (.trim path a) (- b len)))]
    (cond
      (<= (+ start room) end) (cut start end)
      (<= room len) (let [mid (/ (+ start end) 2) a (- mid (/ room 2)) b (+ mid (/ room 2))]
                      (cond (< a 0) (cut 0 room)
                            (< len b) (cut (- len room) len)
                            :else (cut a b)))
      :else path)))

(defn- text-anchor
  "The label's anchor: at its saved offset along `path` (:abs from the start,
  or from the end when negative, else :rel of the length, half by default),
  rounded. Original: yAd."
  [connector ^js path]
  (let [{:keys [abs rel] :as anchor} (get-in connector [:data :text-anchor])
        len (.-length path)
        offset (cond (and abs (pos? abs) (<= abs len)) abs
                     (and abs (neg? abs) (<= (- abs) len)) (+ len abs)
                     :else (* len (or rel 0.5)))
        {:keys [x y]} (->pt (.getPointAt path offset))]
    (merge anchor {:x (js/Math.round x) :y (js/Math.round y)})))

(defn- point-offsets
  "Waypoints with their offset along `path` and their index. Original: gBd."
  [points ^js path]
  (vec (map-indexed (fn [i p] (assoc p :offset (.getOffsetOf path (clj->js (select-keys p [:x :y]))) :segment i))
                    points)))

(defn- route-straight
  "A straight connector, or a smooth curve through its waypoints (:points).
  Original: QDd's straight branch with yBd."
  [connector from-object to-object theme]
  (let [{:keys [from-pos to-pos style from-endpoint to-endpoint points]} (:data connector)
        pt (fn [{:keys [x y]}] #js {:x x :y y})
        base (if (empty? points)
               (unipath/Unipath.line (pt from-pos) (pt to-pos))
               (.smooth (unipath/Unipath.fromPoints (into-array (map pt (concat [from-pos] points [to-pos]))))
                        #js {:type "continuous"}))
        trimmed (trim-path base connector from-object to-object)
        color (:color style :silver)
        tok (token/token-str :bg color)
        col (token/token->csscol :bg color theme :light)
        anchored (assoc-in connector [:data :text-anchor] (text-anchor connector trimmed))
        lab (label anchored trimmed theme)
        drawn (or (:path lab) trimmed)
        line (.trim ^js (.trim ^js drawn (end-trim from-endpoint)) (- (end-trim to-endpoint)))
        last-curve (.-lastCurve trimmed)]
    (update anchored :data #(-> (merge % {:baseline-path (up->paper base)
                                          :untrimmed-path (up->paper base)
                                          :path (up->paper drawn)
                                          :cont-path (up->paper trimmed)
                                          :points (point-offsets points trimmed)
                                          :text-rect (:text-rect lab)}
                                       (ends-and-gfx connector (bounds trimmed) (.toSVGPathData ^js line)
                                                     (curve-end (.-firstCurve trimmed))
                                                     (curve-end (some-> last-curve .reversed)) tok col lab))
                                (dissoc :edges)))))

(defn- elbow-end
  "An end of a drawn elbow path, `a` toward `b` along its first or last run."
  [a b]
  (let [u (dir a b)]
    {:end a :into u :at #(move-by a u %)}))

(defn- route-elbow
  [connector from-object to-object theme]
  (let [{:keys [from-pos to-pos style from-rel from-endpoint to-endpoint]} (:data connector)
        from-rect (when (trim-at? from-object to-object from-rel) (get-in from-object [:data :rect]))
        to-rect (when (trim-at? to-object from-object (:to-rel (:data connector))) (get-in to-object [:data :rect]))
        ;; The bend sits halfway between the objects' edges the line leaves.
        rough (baseline from-pos to-pos (:a from-rel))
        start (exit-point from-pos (second rough) from-rect 0)
        end (exit-point to-pos (nth rough (- (count rough) 2)) to-rect 0)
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
        pts (fn [ps] (paper/path (map (fn [{:keys [x y]}] [x y]) ps) false))
        cont (->paper trimmed base)
        anchored (assoc-in connector [:data :text-anchor] (text-anchor connector (paper->up cont)))
        lab (label anchored (paper->up cont) theme)
        line-d (if lab
                 (.toSVGPathData ^js (.trim ^js (.trim ^js (:path lab) (end-trim from-endpoint)) (- (end-trim to-endpoint))))
                 (line-data trimmed base (end-trim from-endpoint) (end-trim to-endpoint)))]
    (update anchored :data merge
            {:baseline-path (pts base)
             :untrimmed-path (->paper base base)
             :path (if lab (up->paper (:path lab)) cont)
             :cont-path cont
             :edges (cond-> (edges base) pinned? (update 1 dissoc :c))
             :text-rect (:text-rect lab)}
            (ends-and-gfx connector (points-bounds trimmed) line-d
                          (elbow-end (first trimmed) (second trimmed))
                          (elbow-end (last trimmed) (nth trimmed (- n 2))) tok col lab))))

(defn route
  "`connector` with its paths, rect and gfx computed from :from-pos/:to-pos
  (and its waypoints) and the attached objects."
  [connector from-object to-object theme]
  (if (= :straight (get-in connector [:data :connector-type]))
    (route-straight connector from-object to-object theme)
    (route-elbow connector from-object to-object theme)))

(defn path-length
  "The length of stored path `p`."
  [p]
  (.-length ^js (paper->up p)))

(defn point-at
  "The point `offset` along stored path `p`."
  [p offset]
  (->pt (.getPointAt ^js (paper->up p) offset)))

(defn nearest-offset
  "The offset along stored path `p` nearest `pos`. Original: dLg."
  [p {:keys [x y]}]
  (.getOffsetOf (paper->up p) #js {:x x :y y}))

(defn untrimmed-part
  "The part of the untrimmed path from its start (or its end, `reverse?`) to
  where it comes nearest `pos`, as a unipath. Original: moh."
  [untrimmed pos reverse?]
  (let [u (cond-> (paper->up untrimmed) reverse? .reverse)]
    (.slice u 0 (.-pathOffset (.getNearestLocation u #js {:x (:x pos) :y (:y pos)})))))

(defn anchors
  "A straight connector's anchor handles: its ends and waypoints (by
  :segment), then handles between them (without one), halfway along the
  untrimmed path, beside the label when that is in the way, and not within
  `r` of an anchor. Original: soh."
  [connector r]
  (when-let [u (some-> (get-in connector [:data :untrimmed-path]) paper->up)]
    (let [first-pt (->pt (.. u -firstSegment -point))
          last-pt (->pt (.. u -lastSegment -point))
          text-rect (get-in connector [:data :text-rect])
          around (when text-rect (-> text-rect (update :x - r) (update :y - r) (update :width + (* 2 r)) (update :height + (* 2 r))))
          inside? (fn [{:keys [x y]} {rx :x ry :y :keys [width height]}]
                    (and (<= rx x (+ rx width)) (<= ry y (+ ry height))))
          ends (concat [(assoc first-pt :segment :from :offset 0)]
                       (get-in connector [:data :points])
                       [(assoc last-pt :segment :to :offset (.-length u))])
          stops (delay (sort (concat (when text-rect
                                       (map #(.-pathOffset ^js %) (.getIntersections u (unipath/Unipath.rectangle (clj->js text-rect)))))
                                     (map :offset ends))))
          finite? #(and (number? %) (js/isFinite %))
          mids (mapcat (fn [[a b]]
                         (when (and (finite? a) (finite? b) (< a b))
                           (let [m (->pt (.getPointAt u (/ (+ a b) 2)))]
                             (if (and around (inside? m around))
                               (remove #(inside? % around)
                                       (map #(->pt (.getPointAt u %))
                                            [(/ (+ a (apply min (filter #(< a %) @stops))) 2)
                                             (/ (+ b (apply max (filter #(< % b) @stops))) 2)]))
                               [m]))))
                       (partition 2 1 (map :offset ends)))]
      (concat ends
              (remove (fn [m] (some #(<= (js/Math.hypot (- (:x %) (:x m)) (- (:y %) (:y m))) r) ends)) mids)))))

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
        from (when from-id (lookup from-id))
        to (when to-id (lookup to-id))
        from-rect (get-in from [:data :rect])
        to-rect (get-in to [:data :rect])
        c (cond-> connector
            (and from-rect from-rel) (assoc-in [:data :from-pos] (end-pos from-rect from-rel))
            (and to-rect to-rel) (assoc-in [:data :to-pos] (end-pos to-rect to-rel)))]
    (route c from to theme)))

(defmethod move-model/snapping-rect :connector [object]
  ;; Its baseline's bounds.
  (some-> (get-in object [:data :baseline-path]) paper->up bounds))

(defmethod move-model/translate-object :connector [object {dx :x dy :y :as delta}]
  ;; Its ends, waypoints and label anchor move too.
  (let [shift (fn [p] (when p (-> p (update :x + dx) (update :y + dy))))
        moved ((get-method move-model/translate-object :default) object delta)]
    (if (and (zero? dx) (zero? dy))
      moved
      (update moved :data
              (fn [{:keys [points] :as data}]
                (cond-> data
                  (:from-pos data) (update :from-pos shift)
                  (:to-pos data) (update :to-pos shift)
                  (:text-anchor data) (update :text-anchor shift)
                  (seq points) (update :points #(mapv shift %))
                  (paper/path? (:baseline-path data)) (update :baseline-path paper/translate dx dy)
                  (paper/path? (:untrimmed-path data)) (update :untrimmed-path paper/translate dx dy)
                  (paper/path? (:cont-path data)) (update :cont-path paper/translate dx dy)))))))

(defmethod render/render-object :connector [object {:keys [theme lookup]}]
  (if lookup (reroute object lookup theme) object))
