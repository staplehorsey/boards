(ns board.resize.model
  "How a resized object keeps its place. Original: board.resize.state (Gq, Lq, m7b)."
  )

(defn opposite
  "Original: Gq."
  [side]
  (case side :top :bottom :bottom :top :left :right :right :left side))

(defn align
  "`r` placed against `b` by its `x-align`/`y-align` side. Original: Lq."
  [r b x-align y-align]
  (assoc r
         :x (case x-align
              :left (:x b)
              :center (- (+ (:x b) (/ (:width b) 2)) (/ (:width r) 2))
              :right (- (+ (:x b) (:width b)) (:width r))
              (:x r))
         :y (case y-align
              :top (:y b)
              :center (- (+ (:y b) (/ (:height b) 2)) (/ (:height r) 2))
              :bottom (- (+ (:y b) (:height b)) (:height r))
              (:y r))))

;; The kinds of object whose rect is its own to keep when it renders: a
;; freehand fits its strokes, a group its children, a connector its route.
(defmulti keeps-anchor?
  "Whether an object's rendered rect is held against the edge a resize
  anchors (the edge opposite the handle) when its content makes it larger
  than the rect it was resized to. Original: the end of m7b, the generic W9e."
  (fn [object] (get-in object [:data :object-type])))
(defmethod keeps-anchor? :default [_] true)
(doseq [t [:freehand :group :connector :frame]]
  (defmethod keeps-anchor? t [_] false))

(defn anchor-rendered
  "`resized` (rendered at `new-rect`) kept against the edges of `new-rect`
  opposite the handle `horiz`/`vert` when its content made it larger: a text
  that grows as it is narrowed from the left grows to the left no more than
  it must. Original: Lq at the end of m7b with the opposite of the handle's
  sides (the center when resized symmetrically)."
  [resized new-rect {:keys [horiz vert symmetric?]}]
  (let [r (get-in resized [:data :rect])]
    (if (and horiz (keeps-anchor? resized)
             (some? new-rect) (not= (select-keys r [:width :height]) (select-keys new-rect [:width :height])))
      (assoc-in resized [:data :rect]
                (align r new-rect (if symmetric? :center (opposite horiz)) (if symmetric? :center (opposite (or vert :center)))))
      resized)))


(defmulti content-min-size
  "The smallest {:width :height} an object's content fits in, for the object
  at the rect it was resized to (nil for none). Original: the :content-min-fn
  a W9e method gives m7b (I3d for a note, zUe for a shape)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod content-min-size :default [_] nil)

(defn from-left-or-top?
  "Whether a resize's handle (or symmetry) moves the left or top edge: the
  resizes the shape's own W9e gives a content minimum (zUe). Original: the
  test of I3d and zUe."
  [{:keys [horiz vert symmetric?]}]
  (boolean (or symmetric? (= :left horiz) (= :top vert))))

(defn with-content-min
  "`new-rect` grown to `min` (a {:width :height}) on the sides the handle
  moves, kept against the edges opposite it (about its center when
  symmetric). Original: h7b and g7b with the min-size merged."
  [new-rect min {:keys [horiz vert symmetric?] :as ctx}]
  (if (and min (some? horiz))
    (let [r (cond-> new-rect
              (not= :center horiz) (update :width max (:width min 0))
              (not= :center vert) (update :height max (:height min 0)))]
      (if (= r new-rect)
        new-rect
        (align r new-rect (if symmetric? :center (opposite horiz)) (if symmetric? :center (opposite (or vert :center))))))
    new-rect))

(defn fits?
  "Whether `min` (a {:width :height}, or nil) fits in `rect`, within a pixel.
  Original: dUe."
  [rect min]
  (or (nil? min)
      (and (<= (:width min 0) (inc (:width rect))) (<= (:height min 0) (inc (:height rect))))))
