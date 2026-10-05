(ns board.guides.model
  "Snapping moved, placed and resized objects to other objects' edges and
  centers and to equal spacings, else to the grid, and the guide lines that
  show it. Original: board.guides.model and the pure parts of
  board.guides.state.* (main.js:214900-215500, 430395-430410)."
  (:require [geom.rect :as rect]))

(def snap-distance
  "Original: snap-mode-dist (o2c), 12 in every toolbar mode."
  12)

(defn- object-type [object] (get-in object [:data :object-type]))

(defmulti snapping-rect
  "The rect an object snaps with. Original: yN (board.object.model)."
  object-type)
(defmethod snapping-rect :default [object] (get-in object [:data :rect]))

(defn rect-snap-points
  "The vertical (:x) and horizontal (:y) lines of `r` that others snap to.
  Original: Gxb."
  [r]
  [{:x (js/Math.floor (rect/left r)) :rect r}
   {:x (js/Math.floor (+ (:x r) (/ (:width r) 2))) :rect r :center? true}
   {:x (js/Math.floor (rect/right r)) :rect r}
   {:y (js/Math.floor (rect/top r)) :rect r}
   {:y (js/Math.floor (+ (:y r) (/ (:height r) 2))) :rect r :center? true}
   {:y (js/Math.floor (rect/bottom r)) :rect r}])

(defmulti object-snap-points
  "The lines of an object that others snap to. Original: i3c."
  object-type)
(defmethod object-snap-points :default [object] (some-> (snapping-rect object) rect-snap-points))
(defmethod object-snap-points :connector [_] nil)

(def ^:private frame-insets
  "The screen insets of device frames. Original: SHb."
  {:iphone-14 {:left 20 :top 20 :right 20 :bottom 20}
   :iphone-x {:left 24 :top 24 :right 24 :bottom 24}
   :iphone-8 {:left 24 :top 108 :right 24 :bottom 112}
   :desktop {:left 0 :top 36 :right 0 :bottom 0}
   :ipad {:left 56 :top 112 :right 56 :bottom 112}
   :android-tablet {:left 48 :top 132 :right 48 :bottom 132}
   :android {:left 20 :top 60 :right 20 :bottom 52}
   :apple-watch {:left 28 :top 104 :right 28 :bottom 104}})

(defn frame-content-rect
  "A frame's rect inside its device's insets (turned for landscape).
  Original: UHb/THb."
  [object]
  (let [{:keys [left top right bottom] :or {left 0 top 0 right 0 bottom 0}}
        (let [i (get frame-insets (get-in object [:data :frame-type]))]
          (if (= :landscape (get-in object [:data :orientation] :portrait))
            {:top (:right i) :right (:bottom i) :bottom (:left i) :left (:top i)}
            i))
        {:keys [x y width height]} (get-in object [:data :rect])]
    {:x (+ x left) :y (+ y top) :width (- width left right) :height (- height top bottom)}))

(defmethod object-snap-points :frame [object]
  ;; Its outer edges, the centers of its screen, and the screen's edges where
  ;; they differ from the outer ones.
  (let [b (get-in object [:data :rect])
        a (frame-content-rect object)
        f js/Math.floor]
    (cond-> [{:x (f (rect/left b)) :rect b}
             {:x (f (rect/right b)) :rect b}
             {:y (f (rect/top b)) :rect b}
             {:y (f (rect/bottom b)) :rect b}
             {:x (f (:x (rect/center a))) :rect a :center? true}
             {:y (f (:y (rect/center a))) :rect a :center? true}]
      (not= (rect/left b) (rect/left a)) (conj {:x (f (rect/left a)) :rect a})
      (not= (rect/right b) (rect/right a)) (conj {:x (f (rect/right a)) :rect a})
      (not= (rect/top b) (rect/top a)) (conj {:y (f (rect/top a)) :rect a})
      (not= (rect/bottom b) (rect/bottom a)) (conj {:y (f (rect/bottom a)) :rect a}))))

(defmulti show-guides?
  "Whether an object shows and snaps to guides. Original: A3c."
  object-type)
(defmethod show-guides? :default [_] true)
(defmethod show-guides? :connector [_] false)
(defmethod show-guides? :mindmap [_] false)
(defmethod show-guides? :note [object] (nil? (get-in object [:data :parent-object-id])))

(defmulti snap?
  "Whether moving the object snaps. Original: qOf (board.object.model/snap?)."
  (fn [object _parent] (object-type object)))
(defmethod snap? :default [_ _] true)
(defmethod snap? :mindmap [_ _] false)

(defn round-to-grid
  "Original: lK."
  [v grid]
  (let [lo (- v (mod v grid))
        hi (+ lo grid)]
    (if (< (- v lo) (- hi v)) lo hi)))

(defn- snap-point
  "Snaps point `p` to the first snap point within `dist` on each axis (a snap
  point may bring its own :snap-distance-x/-y). Original: K3c."
  [p dist points]
  (reduce (fn [{:keys [snapped-x? snapped-y?] :as p} sp]
            (let [x? (and (:x sp) (not snapped-x?)
                          (< (js/Math.abs (- (:x sp) (:x p))) (:snap-distance-x sp dist)))
                  y? (and (:y sp) (not snapped-y?)
                          (< (js/Math.abs (- (:y sp) (:y p))) (:snap-distance-y sp dist)))]
              (cond-> p
                x? (assoc :x (:x sp) :snapped-x? true)
                y? (assoc :y (:y sp) :snapped-y? true))))
          p points))

(defn- snap-point-or-grid
  "snap-point, then on an axis that didn't snap, the grid. Original: K3c
  with a grid size."
  [p dist points grid]
  (let [{:keys [snapped-x? snapped-y?] :as p} (snap-point p dist points)]
    (cond-> p
      (and (:x p) (not snapped-x?)) (update :x round-to-grid grid)
      (and (:y p) (not snapped-y?)) (update :y round-to-grid grid))))

(defn snap-coordinate
  "Coordinate `v` on `axis` (:x or :y) snapped to `points`, else the grid,
  then to `spacing-points`. Original: N3c, O3c."
  [axis v dist points spacing-points grid]
  (let [p (snap-point-or-grid {axis v} dist points grid)
        p (if spacing-points
            (snap-point-or-grid p dist spacing-points grid)
            p)]
    (get p axis)))

(defn- best-adjustment
  "The smallest snap adjustment on `axis` among the candidates. Original: Q3c."
  [candidates axis]
  (reduce (fn [best {:keys [original snapped]}]
            (if (get snapped (if (= :x axis) :snapped-x? :snapped-y?))
              (let [d (- (get snapped axis) (get original axis))]
                (if (or (nil? best) (< (js/Math.abs d) (js/Math.abs best))) d best))
              best))
          nil candidates))

(defn snap-rect
  "Moves rect `r` so its top-left, bottom-right or center lines up with a snap
  point within `dist`: edges snap to `points`' edges and to `spacing-points`,
  centers to centers. An axis that doesn't line up snaps to `grid-size`.
  Original: R3c."
  ([r dist points grid-size] (snap-rect r dist points nil grid-size))
  ([r dist points spacing-points grid-size]
   (let [centers (filter :center? points)
         edges (remove :center? points)
         floor-point (fn [p] (-> p (update :x js/Math.floor) (update :y js/Math.floor)))
         candidates (for [[p center?] [[{:x (rect/left r) :y (rect/top r)} false]
                                       [{:x (rect/right r) :y (rect/bottom r)} false]
                                       [(rect/center r) true]]
                          :let [p (floor-point p)]
                          c [{:original p :snapped (snap-point p dist (if center? centers edges))}
                             (when-not center? {:original p :snapped (snap-point p dist spacing-points)})]
                          :when c]
                      c)
         dx (best-adjustment candidates :x)
         dy (best-adjustment candidates :y)]
     (cond-> r
       dx (update :x #(js/Math.floor (+ % dx)))
       (and (not dx) grid-size) (update :x round-to-grid grid-size)
       dy (update :y #(js/Math.floor (+ % dy)))
       (and (not dy) grid-size) (update :y round-to-grid grid-size)))))

;; ---------------------------------------------------------------------------
;; Alignment guides

(defn- union [a b]
  (let [l (min (rect/left a) (rect/left b)) t (min (rect/top a) (rect/top b))]
    {:x l :y t :width (- (max (rect/right a) (rect/right b)) l) :height (- (max (rect/bottom a) (rect/bottom b)) t)}))

(defn- matches?
  "Whether snap point `a` lines up with point `b` of the moved rect: the same
  line, and both centers or both edges (or either universal). Original: p3c."
  [a b]
  (and (or (and (:x a) (= (:x a) (:x b)))
           (and (:y a) (= (:y a) (:y b))))
       (or (= (boolean (:center? a)) (boolean (:center? b)))
           (boolean (or (:universal? a) (:universal? b))))))

(defn- guide
  "The guide line from snap point `a` across both rects. Original: q3c."
  [a b]
  (let [r (union (:rect a) (:rect b))]
    {:from {:x (js/Math.round (or (:x a) (rect/left r))) :y (js/Math.round (or (:y a) (rect/top r)))}
     :from-rect (:rect a)
     :to {:x (js/Math.round (or (:x a) (rect/right r))) :y (js/Math.round (or (:y a) (rect/bottom r)))}}))

(defn point-guides
  "Guides from the snap points lining up with point `p` (an anchor or a
  resized edge). Original: s3c."
  [points p]
  (let [p (if (:rect p) p (assoc p :rect (assoc p :width 0 :height 0)))]
    (keep #(when (matches? % p) (guide % p)) points)))

(defn rect-guides
  "Guides from the snap points lining up with rect `r`'s edges and centers.
  Original: v3c."
  [points r]
  (let [[left cx right top cy bottom] (rect-snap-points r)]
    (reduce (fn [out t]
              (cond-> out
                (matches? t left) (conj (assoc (guide t left) :alignment :left))
                (matches? t cx) (conj (assoc (guide t cx) :alignment :center-x))
                (matches? t right) (conj (assoc (guide t right) :alignment :right))
                (matches? t top) (conj (assoc (guide t top) :alignment :top))
                (matches? t cy) (conj (assoc (guide t cy) :alignment :center-y))
                (matches? t bottom) (conj (assoc (guide t bottom) :alignment :bottom))))
            [] points)))

(defn shown-guides
  "Center guides give way when both edges on their axis line up. Original: C3c."
  [guides]
  (let [has? (fn [a] (some #(= a (:alignment %)) guides))
        both-x? (and (has? :left) (has? :right))
        both-y? (and (has? :top) (has? :bottom))]
    (remove (fn [{:keys [alignment]}]
              (or (and both-x? (= :center-x alignment))
                  (and both-y? (= :center-y alignment))))
            guides)))

;; ---------------------------------------------------------------------------
;; Equal spacing

(defn- overlaps-x? "Original: sZa." [a b] (not (or (>= (rect/left a) (rect/right b)) (<= (rect/right a) (rect/left b)))))
(defn- overlaps-y? "Original: tZa." [a b] (not (or (>= (rect/top a) (rect/bottom b)) (<= (rect/bottom a) (rect/top b)))))

(defn- x-span
  "`a` stretched across `b` horizontally. Original: TYa."
  [a b]
  (let [l (max (rect/left a) (rect/left b))]
    (assoc a :x l :width (- (min (rect/right a) (rect/right b)) l))))

(defn- y-span
  "`a` stretched across `b` vertically. Original: UYa."
  [a b]
  (let [t (max (rect/top a) (rect/top b))]
    (assoc a :y t :height (- (min (rect/bottom a) (rect/bottom b)) t))))

(defn- pairs
  "Every pair of `xs`, in order. Original: Y3c (combinations of 2)."
  [xs]
  (let [v (vec xs)]
    (for [i (range (count v)) j (range (inc i) (count v))] [(v i) (v j)])))

(defn- group-by-spacing
  "Spacing → the gaps of that width between the candidates. Original: f4c, g4c."
  [candidates horizontal?]
  (when (<= 2 (count candidates))
    (group-by :spacing
              (keep (fn [[a b]]
                      (let [a (:snap-rect a) b (:snap-rect b)]
                        (if horizontal?
                          (let [d (rect/right a) g (- (rect/left b) d)]
                            (when (and (pos? g) (overlaps-y? a b))
                              {:spacing (js/Math.round g) :x d :y (:y (rect/center (y-span a b))) :width g}))
                          (let [d (rect/bottom a) g (- (rect/top b) d)]
                            (when (and (pos? g) (overlaps-x? a b))
                              {:spacing (js/Math.round g) :x (:x (rect/center (x-span a b))) :y d :height g})))))
                    (pairs candidates)))))

(defn- horizontal-spacing-points
  "Where an object would sit the same gap left or right of a candidate as
  the gaps between other candidates. Original: j4c."
  [candidates groups]
  (for [[d g] groups
        k candidates
        :let [r (:snap-rect k)
              m (rect/left r) q (rect/right r)
              left-guide {:x (- m d) :y (:y (first g)) :width d}
              right-guide {:x q :y (:y (last g)) :width d}]
        p [(when (and (not-any? #(overlaps-x? left-guide %) g) (some #(<= m (:x %)) g))
             {:x (- m d) :pos :left :spacing d :snap-rect r :guide left-guide :spacings g})
           (when (and (not-any? #(overlaps-x? right-guide %) g) (some #(<= (:x %) q) g))
             {:x (+ q d) :pos :right :spacing d :snap-rect r :guide right-guide :spacings g})]
        :when p]
    p))

(defn- vertical-spacing-points
  "Original: k4c."
  [candidates groups]
  (for [[d g] groups
        k candidates
        :let [r (:snap-rect k)
              q (rect/top r) b (rect/bottom r)
              top-guide {:x (:x (first g)) :y (- q d) :height d}
              bottom-guide {:x (:x (last g)) :y b :height d}]
        p [(when (and (not-any? #(overlaps-y? top-guide %) g) (some #(<= b (:y %)) g))
             {:y (- q d) :pos :top :spacing d :snap-rect r :guide top-guide :spacings g})
           (when (and (not-any? #(overlaps-y? bottom-guide %) g) (some #(<= (:y %) q) g))
             {:y (+ b d) :pos :bottom :spacing d :snap-rect r :guide bottom-guide :spacings g})]
        :when p]
    p))

(defn spacing-snap-points
  "Snap points that space an object like its neighbours are spaced.
  `horiz`/`vert` are the candidates beside and above or below it.
  Original: n4c."
  [{:keys [horiz vert]}]
  (concat (horizontal-spacing-points horiz (group-by-spacing horiz true))
          (vertical-spacing-points vert (group-by-spacing vert false))))

(defn spacing-candidates
  "The (up to 20) nearest `objects` beside rect `q` and above or below it, in
  `area` (the visible rect), sorted by position. Each gets its :snap-rect.
  Original: e4c with $3c."
  [objects q area]
  (let [near (fn [strip dist pos]
               (when (and (pos? (:width strip)) (pos? (:height strip)))
                 (->> objects
                      (keep (fn [o]
                              (let [r (snapping-rect o)]
                                (when (and (rect/rect? r) (rect/intersects? r strip)
                                           ;; Touching counts as overlapping here (vZa).
                                           (not (and (<= (rect/left r) (rect/right q)) (>= (rect/right r) (rect/left q))
                                                     (<= (rect/top r) (rect/bottom q)) (>= (rect/bottom r) (rect/top q)))))
                                  (assoc o :snap-rect r)))))
                      (sort-by #(dist (:snap-rect %)))
                      (take 20)
                      (sort-by #(pos (:snap-rect %))))))]
    {:horiz (near {:x (:x area) :y (:y q) :width (:width area) :height (:height q)}
                  (fn [r] (if (< (rect/right q) (rect/left r)) (- (rect/left r) (rect/right q)) (- (rect/left q) (rect/right r))))
                  :x)
     :vert (near {:x (:x q) :y (:y area) :width (:width q) :height (:height area)}
                 (fn [r] (if (< (rect/bottom q) (rect/top r)) (- (rect/top r) (rect/bottom q)) (- (rect/top q) (rect/bottom r))))
                 :y)}))

(defn spacing-guides
  "The gaps to show for spacing points that rect `b` lines up with: the
  smallest spacing per side. Original: o4c."
  [points b]
  (let [by-pos (reduce (fn [m q]
                         (let [pos (:pos q)
                               r? (and (= :top pos) (= (rect/bottom b) (:y q)))
                               t? (and (= :bottom pos) (= (rect/top b) (:y q)))
                               v? (and (= :left pos) (= (rect/right b) (:x q)))
                               y? (and (= :right pos) (= (rect/left b) (:x q)))]
                           (if (and (or v? y? r? t?)
                                    (let [prev (get m pos)] (or (nil? prev) (< (:spacing q) (:spacing prev)))))
                             (let [g (cond-> (:guide q)
                                       (or r? t?) (assoc :x (:x (rect/center (x-span (:snap-rect q) b))))
                                       (or v? y?) (assoc :y (:y (rect/center (y-span (:snap-rect q) b)))))]
                               (assoc m pos (assoc q :guide g)))
                             m)))
                       {} points)]
    (mapcat (fn [[_ q]] (conj (vec (:spacings q)) (:guide q))) by-pos)))
