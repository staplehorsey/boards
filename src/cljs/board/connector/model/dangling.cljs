(ns board.connector.model.dangling
  "The loose end of a connector and where its quick-add button goes.
  Original: kMg, lMg, mMg; rMg's placement of the new object; z1d, y1d and
  l1d (the side the end attaches by); main.js:308862-308910, 232485-232614."
  (:require [board.connector.model :as connector]
            [geom.paper :as paper]))

(defn dangling-end
  "[end attached-object-id] for a connector with one end free (:to when only
  its start is attached), else nil. Original: kMg."
  [connector]
  (let [{:keys [from-id to-id]} (:data connector)]
    (cond (and from-id (not to-id)) [:to from-id]
          (and to-id (not from-id)) [:from to-id])))

(defn tip
  "The free end's point (the line's first or last anchor), and the unit
  vector that leaves the line there. Original: lMg with kqb and qqb (the
  tangent of the end curve, found here from the point a little way in)."
  [connector end]
  (let [path (get-in connector [:data :cont-path])
        len (connector/path-length path)
        eps (min 0.5 (/ len 2))
        segs (paper/segments-of path)
        anchor (fn [seg] (let [[x y] (if (number? (first seg)) seg (first seg))] {:x x :y y}))
        [tip inner] (if (= end :to)
                      [(anchor (last segs)) (connector/point-at path (- len eps))]
                      [(anchor (first segs)) (connector/point-at path eps)])
        clean (fn [n] (if (< (js/Math.abs n) 1e-9) 0 n))
        dx (- (:x tip) (:x inner)) dy (- (:y tip) (:y inner))
        n (js/Math.hypot dx dy)]
    [tip (if (zero? n) {:x 0 :y 0} {:x (clean (/ dx n)) :y (clean (/ dy n))})]))

(defn button-center
  "Where the button sits: 24 screen pixels past the free end. Original: mMg."
  [{tx :x ty :y} {qx :x qy :y} zoom]
  (let [px (+ tx (* qx zoom 24)) py (+ ty (* qy zoom 24))
        s (* zoom 21)
        x (+ (js/Math.floor (- px (/ s 2))) 0.5) y (+ (js/Math.floor (- py (/ s 2))) 0.5)
        w (js/Math.ceil s)]
    {:x (+ x (/ w 2)) :y (+ y (/ w 2))}))

(defn new-object-rect
  "The rect of the object the button adds: `rect` (the attached object's)
  centered where it would touch the free end, which it leaves through the
  line's direction `q`. Original: rMg."
  [{:keys [width height]} {tx :x ty :y} {qx :x qy :y}]
  (let [v (if (and (zero? qx) (zero? qy))
            0
            (min (js/Math.abs (/ (/ width 2) qx)) (js/Math.abs (/ (/ height 2) qy))))
        cx (+ tx (* qx v)) cy (+ ty (* qy v))]
    {:x (- cx (/ width 2)) :y (- cy (/ height 2)) :width width :height height}))

(defn facing-rel
  "How the end attaches to the new object: on the side facing the line, as
  the line's last run goes. Original: z1d with y1d and l1d."
  [connector end]
  (let [edges (vec (get-in connector [:data :edges]))
        n (count edges)
        pos (get-in connector [:data (if (= end :from) :from-pos :to-pos)])
        [run other] (if (= end :from) [(first edges) (get edges 1)] [(peek edges) (get edges (- n 2))])
        axis (if (:x run) :x :y)
        other-axis (if (= axis :x) :y :x)
        a (get other other-axis) c (get pos other-axis)
        side (when (and (>= n 2) a c (not= a c))
               (case [axis (if (< c a) :pos :neg)]
                 [:x :pos] :down [:x :neg] :up [:y :pos] :right [:y :neg] :left))]
    (if (and side (= :elbow (get-in connector [:data :connector-type])))
      (case side
        :up {:rx 0.5 :ry 0 :a :y} :down {:rx 0.5 :ry 1 :a :y}
        :left {:rx 0 :ry 0.5 :a :x} :right {:rx 1 :ry 0.5 :a :x})
      {:rx 0.5 :ry 0.5 :a (if (:x run) :y :x)})))
