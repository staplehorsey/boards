(ns board.mindmap.gfx
  "Where a mind map node's buttons are: the collapse button beside a node
  with children, and the badge counting a collapsed node's nodes.
  Original: kFc, xte/yte, rnf, Fte (main.js:211905, 240918-240970,
  270960-270990).")

(defn style
  "A node's own style value, or the one it inherits."
  [object k]
  (or (get-in object [:data :style k]) (get-in object [:data :inherited-style k])))

(defn side
  "The side a node's children (and its buttons) are on. Original: kFc."
  [object]
  (or (style object :side)
      (if (= :vertical (style object :layout)) :bottom :right)))

(defn collapsed? [object] (boolean (style object :collapsed?)))

(defn side-point
  "The middle of `rect`'s `side`, moved `d` outwards. Original: xte, yte."
  [{:keys [x y width height]} side d]
  (case side
    :left {:x (- x d) :y (+ y (/ height 2))}
    :right {:x (+ x width d) :y (+ y (/ height 2))}
    :top {:x (+ x (/ width 2)) :y (- y d)}
    :bottom {:x (+ x (/ width 2)) :y (+ y height d)}))

(defn- base-rect [object relative?]
  (let [r (get-in object [:data :rect])]
    (if relative? (assoc r :x 0 :y 0) r)))

(defn collapse-button
  "The collapse button's circle {:cx :cy :r}, 20 past the node's side
  (`relative?`: in the node's own coordinates). Original: rnf."
  [object relative?]
  (when-let [r (get-in object [:data :rect])]
    (let [{:keys [x y]} (side-point (base-rect object relative?) (side object) 20)]
      {:cx x :cy y :r 10})))

(defn collapsed-badge-rect
  "The badge beside a collapsed node, wider for longer counts.
  Original: Fte."
  [object relative?]
  (when (get-in object [:data :rect])
    (let [s (side object)
          w (+ 20 (* 7 (dec (max 1 (count (str (get-in object [:data :collapsed-count])))))))
          {:keys [x y]} (side-point (base-rect object relative?) s (+ 10 (/ (if (#{:left :right} s) w 20) 2)))]
      {:x (- x (/ w 2)) :y (- y 10) :width w :height 20})))

(defn in-circle?
  "Whether `pos` is inside circle {:cx :cy :r}, grown by `extra`. Original: hZa."
  [{:keys [cx cy r]} {px :x py :y} & [extra]]
  (<= (js/Math.hypot (- px cx) (- py cy)) (+ r (or extra 0))))
