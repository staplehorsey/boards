(ns board.freehand.model
  "Freehand strokes: the fitted path of the drawn points, its bounds and gfx.
  Original: the :freehand renderer (main.js:490304) and the stroke fitting
  (paper.js simplify).
  TODO(port): pressure, the marker's width and opacity, closed lasso shapes."
  (:require [board.object.render :as render]
            [geom.fit :as fit]
            [geom.paper :as paper]
            [theme.model.token :as token]))

(def stroke-widths {:pen 4 :marker 12})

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
  [points kind color theme]
  (let [segs (segments points)
        w (stroke-widths kind 4)
        {:keys [x y width height]} (bounds segs)
        tok (token/token-str :freehand-stroke color)]
    {:object-type :freehand
     :style {:type kind :color color :deco :outline}
     :rect {:x (- x (/ w 2)) :y (- y (/ w 2)) :width (+ width w) :height (+ height w)}
     :gfx [:path {:d (path-data segs) :fill :none :stroke-linecap :round :stroke-linejoin :round
                  :stroke-width w :data-stroke tok :stroke (token/token->csscol :freehand-stroke color theme :light)}]
     :v 91
     :path (paper/path segs false)}))

(defmethod render/render-object :freehand [object _] object)
