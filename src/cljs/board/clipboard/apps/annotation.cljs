(ns board.clipboard.apps.annotation
  "The annotations (speech bubbles and callouts: a box with an arrow to a point) the converters of other
  apps' clipboards make. An annotation keeps where its arrow's tip is in :arrow-position; with none
  given it is beside the box, as the original's default (X5) says, which keeps the box's width and height
  with it. Original: d2f, X5, ATg, CTg, CVf."
  (:require [board.movable.state.add :as movable-add]))

(defn make
  "A new annotation of board `file-id`, not autosized and not shown. Original: d2f."
  [db file-id]
  (-> (movable-add/new-unstyled-object db {:type :w-annotation :element :annotation} file-id)
      (update :data dissoc :autosize)
      (assoc-in [:data :visible?] false)))

(defn default-arrow
  "Where the arrow of an annotation in `rect` points when it says nothing: 20 beside the box's right
  middle. Original: X5 with ATg."
  [{:keys [x y width height] :as rect}]
  (assoc rect :x (+ x width 20) :y (+ y (/ height 2))))

(defn- turned
  "Point `p` turned `angle` degrees about `center`. Original: CVf."
  [p center angle]
  (let [a (* (/ js/Math.PI 180) angle)
        c (js/Math.cos a) s (js/Math.sin a)
        dx (- (:x p) (:x center)) dy (- (:y p) (:y center))]
    {:x (+ (:x center) (- (* dx c) (* dy s))) :y (+ (:y center) (* dx s) (* dy c))}))

(defn formula-arrow
  "Where the arrow points as the formula values of a callout say (the tail's place as fractions of the
  box and its length, at the size the formula was made for), nil without usable ones. `size` is the
  widget's own size. Original: RVf."
  [{:keys [x y width height] :as rect} angle formula size]
  (let [k (or (:width formula) (:width size)) m (or (:height formula) (:height size))
        {:keys [kx ky tailLenX tailLenY]} formula
        number? #(and (number? %) (js/isFinite %))]
    (when (and (map? formula) (seq formula) (every? number? [k m kx ky tailLenX tailLenY]) (pos? k) (pos? m))
      (turned {:x (+ x (* width kx) (* tailLenX (/ width k))) :y (+ y (* height ky) (* tailLenY (/ height m)))}
              {:x (+ x (/ width 2)) :y (+ y (/ height 2))} (or angle 0)))))

(defn pointing
  "`object` with its arrow's tip at `arrow`. Original: CTg."
  [object arrow]
  (assoc-in object [:data :arrow-position] arrow))
