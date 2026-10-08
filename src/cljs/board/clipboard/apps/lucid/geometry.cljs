(ns board.clipboard.apps.lucid.geometry
  "Lucidchart's units and where its objects are: its points and bounding boxes in board units (Lucid's times
  `*scale*`, 0.8 unless a mockup's devices say otherwise).
  Original: q0, yFf and UFf (main.js:260100-260137)."
  (:require [geom.rect :as rect]))

(def ^:dynamic *scale*
  "How much smaller the board's units are than Lucid's: 0.8, or what fits the devices of a mockup. Original: q0."
  0.8)

(def finite? rect/finite-number?)

(defn sane?
  "Whether `x` is a number that isn't absurd. Original: wFf."
  [x]
  (and (finite? x) (<= (js/Math.abs x) 1e7)))

(defn point
  "The board point of a Lucid point {:x :y}, nil without both. Original: yFf."
  [p]
  (when (map? p)
    (let [{:keys [x y]} p]
      (when (and (finite? x) (finite? y))
        (let [s {:x (* x *scale*) :y (* y *scale*)}]
          (when (and (sane? (:x s)) (sane? (:y s))) s))))))

(defn placement
  "{:rect :angle} of the BoundingBox and Rotation (radians) of `props`, nil when it has none.
  Original: UFf."
  [props]
  (let [{:keys [x y w h]} (:BoundingBox props)
        rotation (:Rotation props)]
    (when (and (every? finite? [x y w h]) (<= 0 w 1e6) (<= 0 h 1e6))
      (let [r {:x (* x *scale*) :y (* y *scale*) :width (* w *scale*) :height (* h *scale*)}]
        (when (every? sane? (vals r))
          {:rect r
           :angle (let [deg (when (finite? rotation) (* (/ 180 js/Math.PI) rotation))]
                    (if (finite? deg) (mod deg 360) 0))})))))
