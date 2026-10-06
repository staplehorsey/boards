(ns board.freehand.model
  "Freehand strokes: the fitted path of the drawn points, its bounds and gfx.
  Original: the :freehand renderer (main.js:490304) and the stroke fitting
  (paper.js simplify).
  TODO(port): pressure."
  (:require [board.object.render :as render]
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

(defn stroke-object-data
  "Data of a new stroke through board `points`."
  [points kind color theme & [deco]]
  (let [deco (or deco :outline)
        segs (segments points)
        w (stroke-width {:type kind :deco deco})
        {:keys [x y width height]} (bounds segs)
        token (stroke-token kind)
        tok (token/token-str token color)]
    {:object-type :freehand
     :style {:type kind :color color :deco deco}
     :rect {:x (- x (/ w 2)) :y (- y (/ w 2)) :width (+ width w) :height (+ height w)}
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
            (assoc-in [:data :rect] (let [{:keys [x y width height]} (bounds segs)]
                                      {:x (- x (/ w 2)) :y (- y (/ w 2)) :width (+ width w) :height (+ height w)}))))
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
