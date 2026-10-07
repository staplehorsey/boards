(ns geom.rect
  "Rectangles {:x :y :width :height} and points {:x :y}.")

(defn left [r] (:x r))
(defn right [r] (+ (:x r) (:width r)))
(defn top [r] (:y r))
(defn bottom [r] (+ (:y r) (:height r)))
(defn center [r] (when r {:x (+ (:x r) (/ (:width r) 2)) :y (+ (:y r) (/ (:height r) 2))}))

(defn finite-number? [x] (and (number? x) (js/isFinite x)))
(defn point? [p] (and (map? p) (finite-number? (:x p)) (finite-number? (:y p))))
(defn rect? [r] (and (point? r) (finite-number? (:width r)) (finite-number? (:height r))))

(defn inset
  "Shrinks by {:left :top :right :bottom}."
  [{:keys [x y width height]} {:keys [left top right bottom]}]
  {:x (+ x left) :y (+ y top) :width (- width left right) :height (- height top bottom)})

(defn outset [{:keys [x y width height]} {:keys [left top right bottom]}]
  {:x (- x left) :y (- y top) :width (+ width left right) :height (+ height top bottom)})

(defn translate [r {dx :x dy :y}] (assoc r :x (+ (:x r) dx) :y (+ (:y r) dy)))
(defn subtract-point [p {dx :x dy :y}] (assoc p :x (- (:x p) dx) :y (- (:y p) dy)))

(defn scale [{:keys [x y width height] :as r} k]
  (if (= 1 k) r (assoc r :x (* x k) :y (* y k) :width (some-> width (* k)) :height (some-> height (* k)))))

(defn round-point [p] (assoc p :x (js/Math.round (:x p)) :y (js/Math.round (:y p))))

(defn round-out
  "`r` rounded outwards to whole units: the position down, the size up. Original: Sq."
  [{:keys [x y width height]}]
  {:x (js/Math.floor x) :y (js/Math.floor y) :width (js/Math.ceil width) :height (js/Math.ceil height)})

(defn contains-point? [r p]
  (when (and r p)
    (and (<= (left r) (:x p) (right r)) (<= (top r) (:y p) (bottom r)))))

(defn contains-rect?
  "Whether `outer` fully contains `inner`."
  [inner outer]
  (and (<= (left outer) (left inner)) (<= (right inner) (right outer))
       (<= (top outer) (top inner)) (<= (bottom inner) (bottom outer))))

(defn intersects?
  "Whether two rects overlap or touch."
  [a b]
  (and (<= (left a) (right b)) (<= (left b) (right a)) (<= (top a) (bottom b)) (<= (top b) (bottom a))))

(defn bounding-rect
  "The rect enclosing all `rects` (nil when empty)."
  [rects]
  (when-let [rs (seq (filter rect? rects))]
    (let [x0 (apply min (map left rs)) y0 (apply min (map top rs))
          x1 (apply max (map right rs)) y1 (apply max (map bottom rs))]
      {:x x0 :y y0 :width (- x1 x0) :height (- y1 y0)})))

(defn clamp [x lo hi] (max lo (min hi x)))

(defn round-to [x decimals]
  (let [k (js/Math.pow 10 decimals)] (/ (js/Math.round (* x k)) k)))
