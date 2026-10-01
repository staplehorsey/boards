(ns geom.fit
  "Fitting cubic Bézier curves to sampled points (Philip J. Schneider's
  algorithm, as paper.js's Path#simplify does). The original simplifies
  freehand strokes with paper.js; this port follows paper.js's PathFitter.")

(defn- v+ [a b] [(+ (a 0) (b 0)) (+ (a 1) (b 1))])
(defn- v- [a b] [(- (a 0) (b 0)) (- (a 1) (b 1))])
(defn- v* [a k] [(* (a 0) k) (* (a 1) k)])
(defn- dot [a b] (+ (* (a 0) (b 0)) (* (a 1) (b 1))))
(defn- dist [a b] (js/Math.hypot (- (a 0) (b 0)) (- (a 1) (b 1))))
(defn- normalize [a] (let [l (js/Math.hypot (a 0) (a 1))] (if (zero? l) [0 0] (v* a (/ 1 l)))))

(def ^:private epsilon 1e-12)
(def ^:private machine-epsilon 1.12e-16)

(defn- evaluate [degree curve t]
  (loop [tmp (vec curve) i 1]
    (if (> i degree)
      (tmp 0)
      (recur (reduce (fn [tmp j] (assoc tmp j (v+ (v* (tmp j) (- 1 t)) (v* (tmp (inc j)) t))))
                     tmp (range (inc (- degree i))))
             (inc i)))))

(defn- chord-length-parameterize [points first last]
  (let [u (reduce (fn [u i] (conj u (+ (peek u) (dist (points i) (points (dec i))))))
                  [0] (range (inc first) (inc last)))
        m (peek u)]
    (if (zero? m) u (mapv #(/ % m) u))))

(defn- generate-bezier [points first last u-prime tan1 tan2]
  (let [pt1 (points first) pt2 (points last)
        [c00 c01 c11 x0 x1]
        (reduce (fn [[c00 c01 c11 x0 x1] i]
                  (let [u (u-prime i) t (- 1 u) b (* 3 u t)
                        b0 (* t t t) b1 (* b t) b2 (* b u) b3 (* u u u)
                        a1 (v* tan1 b1) a2 (v* tan2 b2)
                        tmp (v- (v- (points (+ first i)) (v* pt1 (+ b0 b1))) (v* pt2 (+ b2 b3)))]
                    [(+ c00 (dot a1 a1)) (+ c01 (dot a1 a2)) (+ c11 (dot a2 a2))
                     (+ x0 (dot a1 tmp)) (+ x1 (dot a2 tmp))]))
                [0 0 0 0 0]
                (range (inc (- last first))))
        c10 c01
        det (- (* c00 c11) (* c10 c01))
        [alpha1 alpha2] (if (> (js/Math.abs det) epsilon)
                          [(/ (- (* x0 c11) (* x1 c01)) det) (/ (- (* c00 x1) (* c10 x0)) det)]
                          (let [c0 (+ c00 c01) c1 (+ c10 c11)
                                a (cond (> (js/Math.abs c0) epsilon) (/ x0 c0)
                                        (> (js/Math.abs c1) epsilon) (/ x1 c1)
                                        :else 0)]
                            [a a]))
        seg (dist pt2 pt1)
        eps (* epsilon seg)
        line (v- pt2 pt1)
        [h1 h2] (if (or (< alpha1 eps) (< alpha2 eps))
                  [(v* tan1 (/ seg 3)) (v* tan2 (/ seg 3))]
                  (let [h1 (v* tan1 alpha1) h2 (v* tan2 alpha2)]
                    (if (> (- (dot h1 line) (dot h2 line)) (* seg seg))
                      [(v* tan1 (/ seg 3)) (v* tan2 (/ seg 3))]
                      [h1 h2])))]
    [pt1 (v+ pt1 h1) (v+ pt2 h2) pt2]))

(defn- find-root [curve point u]
  (let [curve1 (mapv (fn [i] (v* (v- (curve (inc i)) (curve i)) 3)) (range 3))
        curve2 (mapv (fn [i] (v* (v- (curve1 (inc i)) (curve1 i)) 2)) (range 2))
        pt (evaluate 3 curve u)
        pt1 (evaluate 2 curve1 u)
        pt2 (evaluate 1 curve2 u)
        diff (v- pt point)
        df (+ (dot pt1 pt1) (dot diff pt2))]
    (if (< (js/Math.abs df) machine-epsilon) u (- u (/ (dot diff pt1) df)))))

(defn- reparameterize [points first last u-prime curve]
  (let [u (mapv (fn [i] (find-root curve (points (+ first i)) (u-prime i))) (range (inc (- last first))))]
    [u (every? (fn [i] (> (u i) (u (dec i)))) (range 1 (count u)))]))

(defn- find-max-error [points first last curve u]
  (reduce (fn [{:keys [error] :as best} i]
            (let [p (evaluate 3 curve (u (- i first)))
                  v (v- p (points i))
                  d (+ (* (v 0) (v 0)) (* (v 1) (v 1)))]
              (if (>= d error) {:error d :index i} best)))
          {:error 0 :index (js/Math.floor (/ (+ (- last first) 1) 2))}
          (range (inc first) last)))

(defn- fit-cubic
  "Appends to `curves` the cubics fitting points[first..last]."
  [curves points error first last tan1 tan2]
  (if (= 1 (- last first))
    (let [pt1 (points first) pt2 (points last) d (/ (dist pt1 pt2) 3)]
      (conj curves [pt1 (v+ pt1 (v* tan1 d)) (v+ pt2 (v* tan2 d)) pt2]))
    (let [u0 (chord-length-parameterize points first last)
          result (loop [i 0 u u0 max-error (max error (* error error)) in-order? true split nil]
                   (if (> i 4)
                     {:split split}
                     (let [curve (generate-bezier points first last u tan1 tan2)
                           {err :error index :index} (find-max-error points first last curve u)]
                       (cond
                         (and (< err error) in-order?) {:curve curve}
                         (>= err max-error) {:split index}
                         :else (let [[u in-order?] (reparameterize points first last u curve)]
                                 (recur (inc i) u err in-order? index))))))]
      (if-let [curve (:curve result)]
        (conj curves curve)
        (let [split (:split result)
              tan-center (normalize (v- (points (dec split)) (points (inc split))))]
          (-> curves
              (fit-cubic points error first split tan1 tan-center)
              (fit-cubic points error split last (v* tan-center -1) tan2)))))))

(defn- dedupe-points [points]
  (reduce (fn [out p] (if (and (seq out) (= p (peek out))) out (conj out p))) [] points))

(defn fit
  "Cubic segments fitting `points` ([x y] pairs) within `error`:
  [[point handle-in handle-out] …], handles relative to their points."
  ([points] (fit points 2.5))
  ([points error]
   (let [points (dedupe-points (mapv vec points))
         n (count points)]
     (cond
       (zero? n) []
       (= 1 n) [[(points 0) [0 0] [0 0]]]
       :else
       (let [curves (fit-cubic [] points error 0 (dec n)
                               (normalize (v- (points 1) (points 0)))
                               (normalize (v- (points (- n 2)) (points (dec n)))))]
         (reduce (fn [segments [p0 c1 c2 p3]]
                   (-> (update segments (dec (count segments)) assoc 2 (v- c1 p0))
                       (conj [p3 (v- c2 p3) [0 0]])))
                 [[(first (first curves)) [0 0] [0 0]]]
                 curves))))))
