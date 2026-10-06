(ns board.freehand.model
  "Freehand strokes: the fitted path of the drawn points, its bounds and gfx.
  Original: the :freehand renderer (main.js:490304) and the stroke fitting
  (paper.js simplify), and the shapes a stroke is detected as. The strokes
  are drawn at a constant width (LOg): the original takes no pointer pressure,
  so neither does the port.
  Original: YOg and OOg (main.js:309860-309930)."
  (:require ["/geom/unipath.js" :as unipath]
            [board.object.render :as render]
            [geom.fit :as fit]
            [geom.paper :as paper]
            [theme.model.token :as token]))

(defn stroke-width
  "A stroke's width by its style. Original: LOg."
  [{:keys [type deco]}]
  (cond (= :marker type) 24 (= :fill deco) 8 :else 4))

(defn stroke-token
  "The color token of a stroke: a marker's is see-through. Original: KOg
  choosing Tak (:freehand-marker-stroke) or NJh (:freehand-stroke)."
  [type]
  (if (= :marker type) :freehand-marker-stroke :freehand-stroke))

(defn- r5 [n] (/ (js/Math.round (* n 100000)) 100000))
(defn- fmt [n] (str (r5 n)))

(defn segments
  "Fitted path segments for board points [{:x :y} …], rounded as paper.js
  exports them."
  [points]
  (mapv (fn [[p hin hout]] [(mapv r5 p) (mapv r5 hin) (mapv r5 hout)])
        (fit/fit (map (fn [{:keys [x y]}] [x y]) points))))

(defn path-data
  "SVG path data of the segments, in paper.js's relative form."
  [segs]
  (let [[[[x y]]] segs]
    (apply str "M" (fmt x) "," (fmt y)
           (for [[[[x0 y0] _ hout] [[x1 y1] hin _]] (partition 2 1 segs)]
             (if (and (= [0 0] hout) (= [0 0] hin))
               (str "l" (fmt (- x1 x0)) "," (fmt (- y1 y0)))
               (str "c" (fmt (hout 0)) "," (fmt (hout 1)) " "
                    (fmt (+ (- x1 x0) (hin 0))) "," (fmt (+ (- y1 y0) (hin 1))) " "
                    (fmt (- x1 x0)) "," (fmt (- y1 y0))))))))

(defn- cubic-extrema
  "Parameters in (0, 1) where one coordinate of a cubic has an extremum."
  [p0 p1 p2 p3]
  (let [a (+ (* -3 p0) (* 9 p1) (* -9 p2) (* 3 p3))
        b (+ (* 6 p0) (* -12 p1) (* 6 p2))
        c (* 3 (- p1 p0))]
    (filter #(< 0 % 1)
            (if (< (js/Math.abs a) 1e-12)
              (if (< (js/Math.abs b) 1e-12) [] [(/ (- c) b)])
              (let [d (- (* b b) (* 4 a c))]
                (if (neg? d) [] [(/ (+ (- b) (js/Math.sqrt d)) (* 2 a)) (/ (- (- b) (js/Math.sqrt d)) (* 2 a))]))))))

(defn- cubic-at [p0 p1 p2 p3 t]
  (let [u (- 1 t)] (+ (* u u u p0) (* 3 u u t p1) (* 3 u t t p2) (* t t t p3))))

(defn bounds
  "The exact bounds of the path."
  [segs]
  (let [pts (concat (map first segs)
                    (mapcat (fn [[[p0 _ hout] [p3 hin _]]]
                              (let [c1 (mapv + p0 hout) c2 (mapv + p3 hin)
                                    ts (concat (cubic-extrema (p0 0) (c1 0) (c2 0) (p3 0))
                                               (cubic-extrema (p0 1) (c1 1) (c2 1) (p3 1)))]
                                (for [t ts]
                                  [(cubic-at (p0 0) (c1 0) (c2 0) (p3 0) t) (cubic-at (p0 1) (c1 1) (c2 1) (p3 1) t)])))
                            (partition 2 1 segs)))
        xs (map first pts) ys (map second pts)]
    {:x (apply min xs) :y (apply min ys) :width (- (apply max xs) (apply min xs)) :height (- (apply max ys) (apply min ys))}))

(defn- stroke-rect
  "The rect of a stroke whose path has `bounds`, a stroke width `w` round it:
  its corner rounded down and its size up."
  [{:keys [x y width height]} w]
  {:x (js/Math.floor (- x (/ w 2))) :y (js/Math.floor (- y (/ w 2)))
   :width (js/Math.ceil (+ width w)) :height (js/Math.ceil (+ height w))})

(defn stroke-object-data
  "Data of a new stroke through board `points`."
  [points kind color theme & [deco]]
  (let [deco (or deco :outline)
        segs (segments points)
        w (stroke-width {:type kind :deco deco})
        token (stroke-token kind)
        tok (token/token-str token color)]
    {:object-type :freehand
     :style {:type kind :color color :deco deco}
     :rect (stroke-rect (bounds segs) w)
     :gfx [:path {:d (path-data segs) :fill :none :stroke-linecap :round :stroke-linejoin :round
                  :stroke-width w :data-stroke tok :stroke (token/token->csscol token color theme :light)}]
     :v 91
     :path (paper/path segs false)}))

(defn lasso-object-data
  "Data of the lasso being drawn through board `points`: a thin dashed line.
  Original: the :freehand renderer (main.js:490304) for the lasso type."
  [points theme]
  (let [segs (segments points)
        {:keys [x y width height]} (bounds segs)
        tok (token/token-str :freehand-lasso :default)]
    {:object-type :freehand
     :style {:type :lasso}
     :rect {:x (- x 0.5) :y (- y 0.5) :width (+ width 1) :height (+ height 1)}
     :gfx [:path {:d (path-data segs) :fill :none :stroke-linecap :round :stroke-linejoin :round
                  :stroke-width 1 :stroke-dasharray "12, 10" :stroke-dashoffset 0
                  :data-stroke tok :stroke (token/token->csscol :freehand-lasso :default theme :light)}]
     :v 91
     :path (paper/path segs false)}))

(defmethod render/render-object :freehand [object {:keys [theme]}]
  ;; The stroke follows the style (set from the context bar): its color, and
  ;; its width, which widens the rect around the path.
  (let [style (get-in object [:data :style])
        color (:color style)
        w (stroke-width style)
        segs (some-> (get-in object [:data :path]) paper/segments-of)
        ;; A stroke written without its drawing (by an agent, through MCP) is
        ;; drawn from its path, as the pen makes it.
        object (if (and (nil? (get-in object [:data :gfx])) color theme (seq segs) (vector? (ffirst segs)))
                 (let [token (stroke-token (:type style))]
                   (assoc-in object [:data :gfx]
                             [:path {:d (path-data segs) :fill :none :stroke-linecap :round :stroke-linejoin :round
                                     :stroke-width w :data-stroke (token/token-str token color)
                                     :stroke (token/token->csscol token color theme :light)}]))
                 object)]
    (if (and color theme (= :path (get-in object [:data :gfx 0])))
      (cond-> (-> object
                  (assoc-in [:data :gfx 1 :data-stroke] (token/token-str (stroke-token (:type style)) color))
                  (assoc-in [:data :gfx 1 :stroke] (token/token->csscol (stroke-token (:type style)) color theme :light)))
        (and (seq segs) (vector? (ffirst segs)) (not= w (get-in object [:data :gfx 1 :stroke-width])))
        (-> (assoc-in [:data :gfx 1 :stroke-width] w)
            (assoc-in [:data :rect] (stroke-rect (bounds segs) w))))
      object)))

(defn- round-segments [segs]
  (mapv (fn [seg] (mapv #(if (number? %) (r5 %) (mapv r5 %)) seg)) segs))

(defn fit-to-rect
  "`object` with its stroke scaled into its rect (less half the stroke width
  on each side). Original: the :freehand resize-object (main.js:490425)."
  [object]
  (let [{:keys [path rect gfx]} (:data object)
        segs (some-> path paper/segments-of)]
    (if (and (seq segs) (vector? (ffirst segs)))
      (let [half (/ (get-in gfx [1 :stroke-width] 4) 2)
            inner {:x (+ (:x rect) half) :y (+ (:y rect) half)
                   :width (- (:width rect) (* 2 half)) :height (- (:height rect) (* 2 half))}
            b (bounds segs)
            scaled (if (and (pos? (:width b)) (pos? (:height b)))
                     (paper/scale path (/ (:width inner) (:width b)) (/ (:height inner) (:height b)) (:x b) (:y b))
                     path)
            moved (paper/translate scaled (- (:x inner) (:x b)) (- (:y inner) (:y b)))
            segs (round-segments (paper/segments-of moved))]
        (-> object
            (assoc-in [:data :path] (paper/path segs false))
            (assoc-in [:data :gfx 1 :d] (path-data segs))))
      object)))

(defn preview-object-data
  "The data of the stroke being drawn along the unipath `path`: a pen's or
  marker's line, or the lasso's dashed one (which has no color of its own).
  Original: the :freehand renderer (main.js:490304) with LOg and NAf."
  [^js path kind color deco theme]
  (let [lasso? (= :lasso kind)
        w (stroke-width {:type kind :deco deco})
        token (stroke-token kind)
        d (.toSVGPathData path)
        b (.-bounds path)
        half (/ w 2)]
    {:object-type :freehand
     :style (cond-> {:type kind} (not lasso?) (assoc :color color) (and (= :pen kind) deco) (assoc :deco deco))
     :rect {:x (- (.-x b) half) :y (- (.-y b) half) :width (+ (.-width b) w) :height (+ (.-height b) w)}
     :gfx [:path (merge {:d (if (= 1 (.-segmentCount path)) (str d "z") d)
                         :fill :none :stroke-linecap :round :stroke-linejoin :round :stroke-width w}
                        (if lasso?
                          {:data-stroke (token/token-str :freehand-lasso :default)
                           :stroke (token/token->csscol :freehand-lasso :default theme :light)
                           :stroke-width 1 :stroke-dasharray "12, 10" :stroke-dashoffset 0}
                          {:data-stroke (token/token-str token color)
                           :stroke (token/token->csscol token color theme :light)}))]
     :v 91}))

;; ---------------------------------------------------------------------------
;; Shape detection

(defn- sample-points
  "Points along `path`, every min(length / 40, 80). Original: MOg."
  [^js path]
  (let [len (.-length path) step (min (/ len 40) 80)]
    (if (pos? step) (mapv #(.getPointAt path %) (range 0 len step)) [])))

(defn- at-least-20
  "`rect` made at least 20 wide and high, about its center. Original: NOg."
  [{:keys [x y width height]}]
  (let [dx (if (< width 20) (/ (- 20 width) 2) 0)
        dy (if (< height 20) (/ (- 20 height) 2) 0)]
    {:x (- x dx) :y (- y dy) :width (+ width (* 2 dx)) :height (+ height (* 2 dy))}))

(def ^:private kappa 0.5522847498307936)

(defn- ellipse-path
  "The closed ellipse in `r` (x, y, width, height), from its right side down
  and round. Original: Irb (Unipath.ellipse)."
  [{:keys [x y width height]}]
  (let [rx (/ width 2) ry (/ height 2) cx (+ x rx) cy (+ y ry) hx (* kappa rx) hy (* kappa ry)
        seg (fn [px py ix iy ox oy] #js {:point #js {:x px :y py} :handleIn #js {:x ix :y iy} :handleOut #js {:x ox :y oy}})]
    (.fromSegments unipath/Unipath
                   #js [(seg (+ cx rx) cy 0 (- hy) 0 hy) (seg cx (+ cy ry) hx 0 (- hx) 0)
                        (seg (- cx rx) cy 0 hy 0 (- hy)) (seg cx (- cy ry) (- hx) 0 hx 0)]
                   true)))

(defn- polygon [points]
  (.fromPoints unipath/Unipath (clj->js (mapv (fn [[x y]] {:x x :y y}) points)) true))

(defn- shape-candidates
  "The shapes `path` may have been meant as: the rectangle round its middle
  80% of points, the ellipse and diamond in its bounds, and the line from
  its start to its end. Original: OOg."
  [^js path]
  (let [pts (sample-points path)
        c (js/Math.floor (* (count pts) 0.1))
        xs (sort (map #(.-x %) pts)) ys (sort (map #(.-y %) pts))
        x0 (first (drop c xs)) x1 (first (drop c (reverse xs)))
        y0 (first (drop c ys)) y1 (first (drop c (reverse ys)))
        {:keys [x y width height] :as box} (let [^js b (.-bounds path)] (at-least-20 {:x (.-x b) :y (.-y b) :width (.-width b) :height (.-height b)}))
        {rx :x ry :y rw :width rh :height} (at-least-20 {:x x0 :y y0 :width (- x1 x0) :height (- y1 y0)})
        segs (.getSegments path 0)
        cx (+ x (/ width 2)) cy (+ y (/ height 2))]
    (when (seq pts)
      [[:rect (polygon [[rx ry] [(+ rx rw) ry] [(+ rx rw) (+ ry rh)] [rx (+ ry rh)]])]
       [:ellipse (ellipse-path box)]
       [:line (.line unipath/Unipath (.-point (first segs)) (.-point (last segs)))]
       [:diamond (polygon [[cx (+ y height)] [x cy] [cx y] [(+ x width) cy]])]])))

(defn- mean [xs] (if (seq xs) (/ (reduce + xs) (count xs)) 0))

(defn- similarity
  "How well the closed or open `shape` fits `path` (0 to 1): how near the
  points of each are to the other, less how different their lengths are.
  Original: the candidates' step in YOg, and TOg."
  [^js path ^js shape]
  (let [lp (.-length path) ls (.-length shape)]
    (if (or (zero? lp) (zero? ls))
      0
      (let [^js b (.-bounds path)
            max-dist (max (.-height b) (.-width b))
            r (/ (min lp ls) (max lp ls))
            length-sim (cond (and (< lp ls) (< r 0.9)) r (and (< ls lp) (< r 0.8)) r :else 1)
            one-way (fn [^js from ^js to]
                      (let [ds (map (fn [^js p] (.getDistance p (.-point (.getNearestLocation to p)))) (sample-points from))]
                        (* length-sim (/ (- max-dist (mean ds)) max-dist))))]
        (mean [(one-way path shape) (one-way shape path)])))))

(defn detect-shape
  "The path of the shape the drawn unipath `path` is taken for (a rectangle,
  ellipse, line or diamond fitting it by 95%), or nil. The stroke is first
  simplified to a rough curve. Original: YOg (Path#simplify with 200)."
  [^js path]
  (let [anchors (mapv (fn [^js s] [(.. s -point -x) (.. s -point -y)]) (.getSegments path 0))
        simple (.fromSegments unipath/Unipath
                              (clj->js (mapv (fn [[[x y] [ix iy] [ox oy]]]
                                               {:point {:x x :y y} :handleIn {:x ix :y iy} :handleOut {:x ox :y oy}})
                                             (fit/fit anchors 200)))
                              false)]
    (->> (shape-candidates simple)
         (map (fn [[_ shape]] {:shape shape :sim (similarity simple shape)}))
         (filter #(>= (:sim %) 0.95))
         (sort-by :sim >)
         first
         :shape)))

(defn shape-object-data
  "Data of a stroke drawn as `shape`, a unipath, in the style of the pen or
  marker."
  [^js shape kind color theme & [deco]]
  (let [deco (or deco :outline)
        w (stroke-width {:type kind :deco deco})
        token (stroke-token kind)
        p (paper/from-json (js/JSON.stringify (unipath/toPaperJSON shape 5)))
        ^js b (.-bounds shape)]
    {:object-type :freehand
     :style {:type kind :color color :deco deco}
     :rect (stroke-rect {:x (.-x b) :y (.-y b) :width (.-width b) :height (.-height b)} w)
     :gfx [:path {:d (paper/path-data p 5) :fill :none :stroke-linecap :round :stroke-linejoin :round
                  :stroke-width w :data-stroke (token/token-str token color)
                  :stroke (token/token->csscol token color theme :light)}]
     :v 91
     :path p}))
