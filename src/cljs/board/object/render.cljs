(ns board.object.render
  "Rendering an object's :gfx (and the text rects it lays out) from its data.
  Original: the render-object multimethod ($W.eL) and its per-type renderers
  (sticky n2d, shape tUe, text …; main.js:461469, 469112, 469571), which lay
  text out with the original's text engine (zO/hicmap). This reproduces their
  output for plain paragraphs.
  TODO(port): mixed marks, lists, links, mentions, text autosize for
  stickies, the other shape types, and every other object type."
  (:require [board.frame.model :as frame]
            [board.text.layout :as layout]
            [clojure.string :as str]
            [geom.paper :as paper]
            [theme.model.token :as token]))

(defn object-type [object] (get-in object [:data :object-type]))

(defn- color-of
  "The light-mode color of token `tok` for `color`, with its token string."
  [theme tok color]
  [(token/token-str tok color) (token/token->csscol tok color theme :light)])

(defn- blocks
  "Content blocks in document order."
  [object]
  (sort-by (comp str :idx val) (get-in object [:data :content])))

(defn- text-line
  "Original: the per-line hiccup of the text engine. A marked run sits in a
  group with an id from its block's key.
  TODO(port): several runs with different marks on a line, underline and
  strike-through decorations."
  [{:keys [text marks idx tag]} x y font-size [data-fill fill]]
  (let [run [:g nil nil
             [:text {:hover-props {} :data-fill data-fill :fill fill}
              [:tspan {:x x :y y :font-family layout/font-family :font-size font-size
                       :font-style (if (contains? marks :i) :italic :normal)
                       :font-weight (if (contains? marks :b) :bold :normal)}
               text]]]]
    [:g (cond (seq marks) [:g {:id (str (first (str/split (str idx) #"/")) "-1")} run]
              (#{:ul :ol :checklist} tag) [:g run]
              :else run)]))

(defn- list-marker
  "What goes before a list block's first line: a bullet, its number or a
  checkbox (at 27px; scaled from it otherwise). Original: the list block
  renderers of the text engine.
  TODO(port): checked boxes, nested lists, sizes other than 27px exactly."
  [{:keys [tag number]} x y lh base font-size [tok col]]
  (let [k (/ font-size 27)]
    (case tag
      :ul [:rect {:x (+ x (* k 18.5)) :y (+ y (/ lh 2) -3.5) :width 6 :height 6 :rx 3
                  :data-fill tok :fill col :data-stroke tok :stroke col :stroke-width 1}]
      :ol [:text {:data-fill tok :fill col :font-family layout/font-family :font-size font-size :font-style :normal
                  :font-weight :normal :text-anchor :end :x (+ x (* k 36)) :y (+ y base)}
           (str (or number 1) ".")]
      :checklist [:g
                  [:rect {:fill "rgba(0,0,0,0)" :width 17 :height 17 :x (+ x (* k 13.5)) :y (+ y (* k 9.5))}]
                  [:rect {:data-stroke (str "text/" (second (str/split tok #"/"))) :fill :none :height 19.5 :rx 2.75 :ry 2.75
                          :stroke col :stroke-width 2.5 :width 19.5 :x (+ x (* k 12.25)) :y (+ y (* k 8.25))}]]
      nil)))

(defn- text-gfx
  "[:g.content …] for laid-out blocks: [[block-id lines] …]; `line-x` gives a
  line's x, lines start at `top`."
  [laid-out top font-size line-x fill]
  (let [lh (layout/line-height font-size)
        base (layout/baseline font-size)]
    ;; Each block in its own group (one block or several alike).
    (into [:g.content]
          (map (fn [block] [:g block]))
           (second
            (reduce (fn [[y out] [_ lines]]
                      (let [indent (:indent (first lines) 0)
                            lines-gfx (map-indexed (fn [i line]
                                                     (text-line line (+ (line-x line) indent) (+ y (* i lh) base) font-size fill))
                                                   lines)]
                        [(+ y (* lh (count lines)))
                         (conj out (if-let [m (list-marker (first lines) (line-x (first lines)) y lh base font-size fill)]
                                     [:g m (into [:g] lines-gfx)]
                                     (into [:g] lines-gfx)))]))
                    [top []]
                    laid-out)))))

(defn- list-indent
  "How far a list block's text is indented (44px at 27px, scaled).
  TODO(port): the original's indent per font size and nesting level."
  [font-size tag]
  (if (#{:ul :ol :checklist} tag) (js/Math.round (* font-size (/ 44 27))) 0))

(defn- lay-out [object font-size max-width]
  (let [bs (blocks object)
        ;; Numbered blocks count up through each run of them.
        numbers (second (reduce (fn [[n out] [id b]]
                                  (if (= :ol (:tag b)) [(inc n) (assoc out id (inc n))] [0 out]))
                                [0 {}] bs))]
    (for [[id block] bs
          :let [indent (list-indent font-size (:tag block))]]
      [id (mapv #(assoc % :idx (:idx block) :tag (:tag block) :indent indent :number (numbers id))
                (layout/break-lines (layout/block-text block) font-size (some-> max-width (- indent))
                                    (layout/block-marks block)))])))

(defn- has-text? [object] (some (comp seq layout/block-text val) (get-in object [:data :content])))

(defmulti render-object
  "`object` with :gfx and text rects rendered. `ctx` is {:theme :user-id}."
  (fn [object _ctx] (object-type object)))

(defmethod render-object :default [object _] object)

;; ---------------------------------------------------------------------------
;; Sticky notes

(def ^:private sticky-font-sizes {:l1 27 :l2 22})

(defmethod render-object :simple-note [object {:keys [theme]}]
  (let [{:keys [x y width height] :as r} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :dark-purple)
        font-size (get sticky-font-sizes (get-in object [:data :style :font-size] :l1) 27)
        [fill-tok fill] (color-of theme :sticky-fill color)
        [_ outline :as outline-col] (color-of theme :sticky-outline color)
        text-col (color-of theme :sticky-text color)
        ;; Padding grows with the note (6% of its width, 4 to 20px); an
        ;; autosized note pads as at 240px. Original: the :simple-note padding (mL).
        pad (-> (* 0.06 (if (get-in object [:data :autosize]) 240 width)) js/Math.ceil (max 4) (min 20))
        laid-out (lay-out object font-size (- width (* 2 pad)))
        lh (layout/line-height font-size)
        tx (+ x pad)
        ty (+ y pad)
        block-w (fn [lines] (+ (:indent (first lines) 0) (layout/text-width lines)))
        text-rect {:x tx :y ty :width (reduce max 0 (map (comp block-w second) laid-out))
                   :height (* lh (reduce + (map (comp count second) laid-out)))}
        author (get-in object [:data :author-id])
        show-author? (and (get-in object [:data :style :show-author?]) author (has-text? object))]
    (-> object
        (assoc-in [:data :text-rect] text-rect)
        ;; A checklist block's box is a hitbox (clicking it checks the item).
        ;; TODO(port): checking items (the hitbox's click handler).
        (assoc-in [:data :hitboxes]
                  (some->> (second (reduce (fn [[y out] [id lines]]
                                             [(+ y (* lh (count lines)))
                                              (cond-> out
                                                (= :checklist (:tag (first lines)))
                                                (conj {:box {:x (+ tx 11) :y (+ y 7) :width 22 :height 22}
                                                       :element {:block-id id :id nil :tag :checklist}}))])
                                           [ty []] laid-out))
                           seq
                           (apply list)))
        (update-in [:data :content]
                   (fn [content]
                     (first
                      (reduce (fn [[content y] [id lines]]
                                (let [h (* lh (count lines))
                                      indent (:indent (first lines) 0)
                                      r {:x tx :y y :width (block-w lines) :height h}]
                                  [(update content id assoc :rect r
                                           :text-rect {:x (+ tx indent) :y y :width (layout/text-width lines) :height h})
                                   (+ y h)]))
                              [content ty] laid-out))))
        (assoc-in [:data :gfx]
                  [:g
                   [:rect {:x x :y y :width width :height height :rx 2 :data-fill fill-tok :fill fill}]
                   [:rect {:x (+ x 0.5) :y (+ y 0.5) :width (dec width) :height (dec height) :rx 2 :fill "rgba(0,0,0,0)"
                           :data-stroke (first outline-col) :stroke outline}]
                   (when show-author?
                     [:g
                      [:avatar {:user-id author :x (+ x 10.5) :y (+ y height -30.5) :height 20 :width 20}]
                      [:author-name {:user-id author :x (+ x 34.5) :y (+ y height -20.5) :avatar-padding 10 :avatar-size 20
                                     :fade-fill fill :data-fill (first text-col) :fill (second text-col)}]])
                   (text-gfx laid-out ty font-size (constantly tx) text-col)])
        (update :data dissoc :content-rect)
        (assoc-in [:data :rect] r))))

;; ---------------------------------------------------------------------------
;; Shapes

;; Shape outlines are paper.js paths, stored with 5-decimal numbers.

(def ^:private kappa 0.5522847498)
(defn- r5 [v] (/ (js/Math.round (* v 100000)) 100000))

(defn- small? "Original: PTe." [{:keys [width height]}] (and (< width 40) (< height 40)))

(defn- rounded-rect-path
  "A rect with corners of radius `r`, as paper.js builds it (Path.Rectangle
  with a radius)."
  [{:keys [x y width height]} r]
  (let [h (r5 (* r kappa))]
    (paper/path [[[(+ x r) y] [(- h) 0] [0 0]]
                 [[(+ x width (- r)) y] [0 0] [h 0]]
                 [[(+ x width) (+ y r)] [0 (- h)] [0 0]]
                 [[(+ x width) (+ y height (- r))] [0 0] [0 h]]
                 [[(+ x width (- r)) (+ y height)] [h 0] [0 0]]
                 [[(+ x r) (+ y height)] [0 0] [(- h) 0]]
                 [[x (+ y height (- r))] [0 h] [0 0]]
                 [[x (+ y r)] [0 0] [0 (- h)]]]
                true)))

(defn- ellipse-path
  "An ellipse filling `rect`, from its right point clockwise (paper.js
  Path.Ellipse)."
  [{:keys [x y width height]}]
  (let [rx (/ width 2) ry (/ height 2) cx (+ x rx) cy (+ y ry)
        hx (r5 (* rx kappa)) hy (r5 (* ry kappa))]
    (paper/path [[[(+ cx rx) cy] [0 (- hy)] [0 hy]]
                 [[cx (+ cy ry)] [hx 0] [(- hx) 0]]
                 [[(- cx rx) cy] [0 hy] [0 (- hy)]]
                 [[cx (- cy ry)] [(- hx) 0] [hx 0]]]
                true)))

(def ^:dynamic ^:private *exact-paths*
  "While true, rounded polygons keep the original's unrounded numbers (its
  path data is written from them); stored paths keep 5 decimals."
  false)

(defn- rounded-polygon-path
  "The closed polygon through `points` with each corner rounded by `r` (at
  most half of each edge): the corner starts and ends that far along its
  edges, its handles point at the corner. Original: roundCorners (krb)."
  [points r]
  (let [n (count points)
        exact? *exact-paths*
        q (if exact? identity r5)
        ;; `d` scaled to length `len`. Original: uob.
        scaled (fn [[dx dy] len] (let [l (js/Math.hypot dx dy)] (if (zero? l) [0 0] [(* dx (/ len l)) (* dy (/ len l))])))]
    (paper/path
     (mapcat (fn [i]
               (let [[vx vy :as v] (nth points i)
                     [ax ay] (nth points (mod (dec (+ i n)) n))
                     [bx by] (nth points (mod (inc i) n))
                     m [(- vx ax) (- vy ay)]
                     k [(- vx bx) (- vy by)]
                     da (min r (/ (js/Math.hypot (m 0) (m 1)) 2) (/ (js/Math.hypot (k 0) (k 1)) 2))
                     [mx my] (scaled m da)
                     [kx ky] (scaled k da)
                     ;; The handle length is rounded first, as stored.
                     h (if exact? 0.552284 (/ (r5 (* da kappa)) da))]
                 [[[(q (- vx mx)) (q (- vy my))] [0 0] [(q (* mx h)) (q (* my h))]]
                  [[(q (- vx kx)) (q (- vy ky))] [(q (* kx h)) (q (* ky h))] [0 0]]]))
             (range n))
     true)))

(defmulti shape-path
  "The outline of a shape. Original: render-shape (VZ) per :shape-type."
  (fn [object] (get-in object [:data :shape-type])))

(defmethod shape-path :default [object]
  (let [r (get-in object [:data :rect])] (rounded-rect-path r (if (small? r) 1.5 3))))

(defmethod shape-path :pill [object]
  (let [{:keys [width height] :as r} (get-in object [:data :rect])] (rounded-rect-path r (/ (min width height) 2))))

(defmethod shape-path :ellipse [object] (ellipse-path (get-in object [:data :rect])))

(defmethod shape-path :diamond [object]
  (let [{:keys [x y width height] :as r} (get-in object [:data :rect])
        cx (+ x (/ width 2)) cy (+ y (/ height 2))]
    (rounded-polygon-path [[cx (+ y height)] [x cy] [cx y] [(+ x width) cy]] (if (small? r) 1.5 3))))

(defn- round-to-grid
  "`v` to the nearest multiple of `grid` (halfway goes up). Original: lK."
  [v grid]
  (let [lo (- v (mod v grid)) hi (+ lo grid)]
    (if (< (- v lo) (- hi v)) lo hi)))

(def ^:private shape-grid 12)

(defn- slant
  "How far a parallelogram's sides lean: the height over tan(`angle`),
  rounded to the grid unless the shape is small. Original: eUe."
  [{:keys [height] :as r} angle]
  (let [c (/ height (js/Math.tan (* angle (/ js/Math.PI 180))))]
    (if (small? r) c (round-to-grid c shape-grid))))

(defn- parallelogram-points
  "Original: gUe."
  [{:keys [x y width height] :as r} angle]
  (let [c (slant r angle) right (+ x width) bottom (+ y height)]
    (if (pos? c)
      [[(+ x c) y] [right y] [(- right c) bottom] [x bottom]]
      [[x y] [(+ right c) y] [right bottom] [(- x c) bottom]])))

;; Rotatable shapes are drawn in their unturned rect, then turned about its
;; centre (paper.js rotate on the polygon before rounding its corners).
(defn- angle-of [object] (get-in object [:data :angle] 0))

(defn- unturned
  "The rect a shape turned by `angle` (a multiple of 90) is drawn in."
  [{:keys [x y width height] :as r} angle]
  (if (#{90 270} (mod angle 360))
    (assoc r :width height :height width :x (- (+ x (/ width 2)) (/ height 2)) :y (- (+ y (/ height 2)) (/ width 2)))
    r))

(defn- turn-points [points angle {:keys [x y width height]}]
  (if (zero? (mod angle 360))
    points
    (let [cx (+ x (/ width 2)) cy (+ y (/ height 2))
          a (* angle (/ js/Math.PI 180)) c (js/Math.cos a) s (js/Math.sin a)
          ;; Exact quarter turns, as paper.js computes them.
          [c s] (case (mod angle 360) 90 [0 1] 180 [-1 0] 270 [0 -1] [c s])]
      (mapv (fn [[px py]] (let [dx (- px cx) dy (- py cy)] [(+ cx (- (* c dx) (* s dy))) (+ cy (* s dx) (* c dy))]))
            points))))

(defn- turned-polygon
  "The rounded polygon of `points-fn` (given the unturned rect) turned by the
  shape's angle."
  [object points-fn]
  (let [r (get-in object [:data :rect])
        angle (angle-of object)
        u (unturned r angle)]
    (rounded-polygon-path (turn-points (points-fn u) angle r) (if (small? u) 1.5 3))))

(defmethod shape-path :parallelogram [object]
  (turned-polygon object #(parallelogram-points % 71.565)))

(defmethod shape-path :flipped-parallelogram [object]
  (turned-polygon object #(parallelogram-points % 108.435)))

(defmethod shape-path :triangle [object]
  (turned-polygon object (fn [{:keys [x y width height]}]
                           [[x (+ y height)] [(+ x (/ width 2)) y] [(+ x width) (+ y height)]])))

(defmethod shape-path :hexagon [object]
  (turned-polygon object (fn [{:keys [x y width height] :as r}]
                           (let [k (min (/ width (js/Math.tan (* 75.964 (/ js/Math.PI 180)))) (/ height 3))
                                 g (if (small? r) k (round-to-grid k shape-grid))
                                 cx (+ x (/ width 2)) right (+ x width) bottom (+ y height)]
                             [[right (- bottom g)] [cx bottom] [x (- bottom g)] [x (+ y g)] [cx y] [right (+ y g)]]))))

;; Trapezoids lean like parallelograms, on one side each. Original: hUe.
(defn- trapezoid-points [{:keys [x y width height] :as r} angle]
  (let [c (slant r angle) right (+ x width) bottom (+ y height)]
    (if (pos? c)
      [[(+ x c) y] [(- right c) y] [right bottom] [x bottom]]
      [[x y] [right y] [(+ right c) bottom] [(- x c) bottom]])))

(defmethod shape-path :trapezoid [object]
  (turned-polygon object #(trapezoid-points % 71.565)))

(defmethod shape-path :flipped-trapezoid [object]
  (turned-polygon object #(trapezoid-points % 108.435)))

(defn ellipse-point
  "A point on the side of the ellipse at `c` with radii `rx` `ry`, with its
  handles running clockwise. Original: esb."
  [side [cx cy] rx ry]
  ;; esb's unit circle (Jrb) rounds the constant to six places.
  (let [hx (r5 (* rx 0.552284)) hy (r5 (* ry 0.552284))]
    (case side
      :right [[(+ cx rx) cy] [0 (- hy)] [0 hy]]
      :bottom [[cx (+ cy ry)] [hx 0] [(- hx) 0]]
      :left [[(- cx rx) cy] [0 hy] [0 (- hy)]]
      :top [[cx (- cy ry)] [(- hx) 0] [hx 0]])))

(defn- cylinder-ry
  "The cylinder's cap radius: an eighth of its width, at most a sixth of its
  height, rounded to the grid when larger than it. Original: pUe."
  [{:keys [width height]}]
  (let [v (min (/ width 8) (/ height 6))] (if (< shape-grid v) (round-to-grid v shape-grid) v)))

(defn- brace-size "Original: jUe's b." [{:keys [width height]}] (min 20 (/ height 8) (/ width 4)))

(defmulti content-padding
  "Extra space a shape keeps around its text: {:top :bottom :left :right}.
  Original: the :content-padding render-shape methods pass to ZTe."
  (fn [object] (get-in object [:data :shape-type])))

(defmethod content-padding :default [_] nil)

(defmethod content-padding :cylinder [object]
  (let [g (* 2 (cylinder-ry (get-in object [:data :rect])))]
    {:top g :bottom (round-to-grid (/ g 4) shape-grid)}))

;; TODO(port): braces turned by the shape's angle pad another side.
(defmethod content-padding :left-brace [object] {:right (* 2 (brace-size (get-in object [:data :rect])))})
(defmethod content-padding :right-brace [object] {:left (* 2 (brace-size (get-in object [:data :rect])))})

(defn- ellipse-point-reversed
  "`ellipse-point` with its handles running counterclockwise. Original: Prb
  with :reversed?."
  [side c rx ry]
  (let [[p hin hout] (ellipse-point side c rx ry)] [p hout hin]))

(defmethod shape-path :left-brace [object]
  ;; Down the right edge from the top corner, in to the point at the middle
  ;; and back out to the bottom corner. Original: jUe.
  ;; TODO(port): turning by the shape's angle (Tqb).
  (let [{:keys [x y width height] :as r} (get-in object [:data :rect])
        b (brace-size r)
        right (+ x width)
        t (- right b b)
        cy (+ y (/ height 2))
        v [right (+ y b)]
        r' [right (- (+ y height) b)]
        yv [t (- cy b)]
        bv [t (+ cy b)]]
    (paper/path [(ellipse-point-reversed :top v b b)
                 (ellipse-point-reversed :left v b b)
                 (ellipse-point :right yv b b)
                 (ellipse-point :bottom yv b b)
                 [t cy]
                 (ellipse-point :top bv b b)
                 (ellipse-point :right bv b b)
                 (ellipse-point-reversed :left r' b b)
                 (ellipse-point-reversed :bottom r' b b)]
                false)))

(defmethod shape-path :cylinder [object]
  ;; The outline: the whole top ellipse, the right side, the bottom's front
  ;; half and the left side, left open. Original: the :cylinder render-shape
  ;; (pUe, mUe, nUe).
  ;; TODO(port): the filled body path (:outline-path) and rotation.
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        rx (/ width 2)
        ry (cylinder-ry {:width width :height height})
        cx (+ x rx)
        top [cx (+ y ry)]
        bottom [cx (- (+ y height) ry)]]
    (paper/path [(ellipse-point :right top rx ry)
                 (ellipse-point :bottom top rx ry)
                 (ellipse-point :left top rx ry)
                 (ellipse-point :top top rx ry)
                 (ellipse-point :right top rx ry)
                 (ellipse-point :right bottom rx ry)
                 (ellipse-point :bottom bottom rx ry)
                 (ellipse-point :left bottom rx ry)
                 [x (+ y ry)]]
                false)))

(defmulti outline-path
  "The closed outline a shape is hit-tested by, when it isn't its path.
  Original: the render-shape methods' :outline-path.
  TODO(port): the bracket's (a paper.js union of its band and its text)."
  (fn [object] (get-in object [:data :shape-type])))
(defmethod outline-path :default [_] nil)

(defmethod outline-path :cylinder [object]
  ;; The whole body: the top cap's back half and the bottom cap's front half.
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        rx (/ width 2)
        ry (cylinder-ry {:width width :height height})
        cx (+ x rx)
        top [cx (+ y ry)]
        bottom [cx (- (+ y height) ry)]]
    (paper/path [(ellipse-point :left top rx ry)
                 (ellipse-point :top top rx ry)
                 (ellipse-point :right top rx ry)
                 (ellipse-point :right bottom rx ry)
                 (ellipse-point :bottom bottom rx ry)
                 (ellipse-point :left bottom rx ry)
                 [x (+ y ry)]]
                true)))

(def ^:private shape-font-size 18)
(def ^:private shape-padding 8)

(defmulti shape-text-box
  "The x and width text gets inside a shape."
  (fn [object] (get-in object [:data :shape-type])))

(defmethod shape-text-box :default [object]
  (let [{:keys [x width]} (get-in object [:data :rect])
        {:keys [left right] :or {left 0 right 0}} (content-padding object)]
    {:x (+ x shape-padding left) :width (- width (* 2 shape-padding) left right)}))

(defmethod shape-text-box :diamond [object]
  (let [{:keys [x width]} (get-in object [:data :rect])]
    {:x (+ x (/ width 4)) :width (/ width 2)}))

(defn- parallelogram-text-box [object angle]
  (let [{:keys [x width] :as r} (get-in object [:data :rect])
        c (js/Math.abs (slant r angle))]
    {:x (+ x c) :width (- width (* 2 c))}))

(defmethod shape-text-box :parallelogram [object] (parallelogram-text-box object 71.565))
(defmethod shape-text-box :flipped-parallelogram [object] (parallelogram-text-box object 108.435))

(defn- shape-text-top
  "Where text `text-h` tall starts in a shape, by its vertical alignment.
  TODO(port): the original's insets for :top and :bottom per shape type (only
  the triangle's bottom inset is checked)."
  [object text-h]
  (let [{:keys [y height]} (get-in object [:data :rect])
        {:keys [top bottom] :or {top 0 bottom 0}} (content-padding object)]
    (case (get-in object [:data :style :vertical-align])
      :top (+ y 4 top)
      :bottom (- (+ y height) text-h 4 bottom)
      (- (+ y (/ (+ height top (- bottom)) 2)) (/ text-h 2)))))

(defmethod render-object :shape [object {:keys [theme]}]
  ;; TODO(port): the star, cloud, divider, annotation and table shapes (their
  ;; render-shape methods), and the hit-test outline paths (:outline-path).
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :white)
        [fill-tok fill] (color-of theme :fill-outline color)
        [stroke-tok stroke] (color-of theme :stroke-outline color)
        text-col (color-of theme :text color)
        box (shape-text-box object)
        laid-out (lay-out object shape-font-size (:width box))
        lines (mapcat second laid-out)
        lh (layout/line-height shape-font-size)
        text-h (* lh (count lines))
        cx (+ x (/ width 2))
        top (shape-text-top object text-h)
        path (shape-path object)
        d (paper/path-data (binding [*exact-paths* true] (shape-path object)) 5)
        widest (reduce max 0 (map :width lines))
        ;; Braces have no fill (jUe's :no-fill?) and keep their center.
        brace? (#{:left-brace :right-brace} (get-in object [:data :shape-type]))
        ;; Text centers in its box (off the rect's center when padded).
        text-cx (+ (:x box) (/ (:width box) 2))
        align (get-in object [:data :style :text-align] :center)
        line-x (fn [center]
                 (fn [{:keys [width]}]
                   (case align
                     :left (:x box)
                     :right (- (+ (:x box) (:width box)) width)
                     (- center (/ width 2)))))
        content-x (case align
                    :left (:x box)
                    :right (- (+ (:x box) (:width box)) (js/Math.ceil widest))
                    (- text-cx (/ (js/Math.ceil widest) 2)))]
    (-> object
        (cond-> brace? (assoc-in [:data :center] {:x cx :y (+ y (/ height 2))}))
        (as-> o (if-let [outline (outline-path o)]
                  (assoc-in o [:data :outline-path] outline)
                  (update o :data dissoc :outline-path)))
        (assoc-in [:data :path] path)
        (assoc-in [:data :text-rect] (assoc box :y top :height text-h))
        (as-> o (if (has-text? o)
                  (assoc-in o [:data :text-content-rect] {:x content-x :y top
                                                          :width (js/Math.ceil widest) :height text-h})
                  (update o :data dissoc :text-content-rect)))
        (assoc-in [:data :gfx]
                  (if brace?
                    (let [[tok col] (color-of theme :bg color)]
                      [:g
                       [:path {:d d :fill :none :stroke-linecap :round :stroke-linejoin :round :stroke-width 2
                               :data-stroke tok :stroke col}]
                       (text-gfx laid-out top shape-font-size (line-x text-cx) text-col)])
                    [:g
                     [:path {:d d :data-fill fill-tok :fill fill}]
                     [:path {:d d :fill :none :stroke-linecap :round :stroke-linejoin :round :stroke-width 2
                             :data-stroke stroke-tok :stroke stroke}]
                     (text-gfx laid-out top shape-font-size (line-x cx) text-col)])))))

;; ---------------------------------------------------------------------------
;; Text

(def ^:private text-font-size 18)

(defmethod render-object :text [object {:keys [theme]}]
  ;; An autosized text is as wide as its text; otherwise (once resized) it
  ;; keeps its width and wraps in it.
  ;; TODO(port): alignment and font sizes.
  (let [{:keys [x y width]} (get-in object [:data :rect])
        fixed? (and (not (get-in object [:data :autosize])) (number? width))
        color (get-in object [:data :style :color] :default)
        text-col (color-of theme :text-col color)
        laid-out (lay-out object text-font-size (when fixed? width))
        lines (mapcat second laid-out)
        r {:x x :y y :width (if fixed? width (layout/text-width lines))
           :height (* (layout/line-height text-font-size) (count lines))}]
    (-> object
        (assoc-in [:data :rect] r)
        (assoc-in [:data :text-rect] r)
        (assoc-in [:data :gfx] (text-gfx laid-out y text-font-size (constantly x) text-col)))))

(defn text-of [object] (str/join "\n" (map (comp layout/block-text val) (blocks object))))

;; ---------------------------------------------------------------------------
;; Sections

;; Device frames: the screen's background (with the screen's corners on an
;; iPhone 14), and over the frame's contents the status bar and keyboard
;; images, the label and the device's border. Original: render-frame ($Zc,
;; nQm), m0c with a_c, and render-frame-border (b_c).

(defn- fill-attrs [theme tok color] (let [[t c] (color-of theme tok color)] {:data-fill t :fill c}))
(defn- stroke-attrs [theme tok color] (let [[t c] (color-of theme tok color)] {:data-stroke t :stroke c}))

(defn- frame-image
  "One status bar or keyboard image, when the frame shows it. Original: a_c."
  [object {:keys [key image-paths dark-image-paths image-sizes align]} dark?]
  (let [v (get-in object [:data key])
        k (if (frame/landscape? object) [:landscape v] v)
        path (or (when dark? (get dark-image-paths k)) (get image-paths k))]
    (when-let [href (some-> path frame/resource-url)]
      (let [b (frame/content-rect object)
            {:keys [width height]} (get image-sizes k)]
        [:image {:x (:x b) :y (if (= :bottom align) (- (+ (:y b) (:height b)) height) (:y b))
                 :width width :height height :xlink-href href}]))))

(defn- device-transform
  "Turned a quarter turn for landscape."
  [object {:keys [x y height]}]
  (if (frame/landscape? object)
    (str "translate(" x " " (+ y height) ") rotate(-90)")
    (str "translate(" x " " y ")")))

(defn- device-dims
  "[width height] of the device upright."
  [object {:keys [width height]}]
  (if (frame/landscape? object) [height width] [width height]))

(defmulti frame-border
  "The device drawn around a frame. Original: render-frame-border (b_c)."
  (fn [object _theme _color] (frame/frame-type object)))
(defmethod frame-border :default [_ _ _] nil)

(defmethod frame-border :desktop [object theme color]
  (let [{:keys [x y width] :as r} (get-in object [:data :rect])
        c width]
    [:g {:transform (str "translate(" x " " y ")")}
     [:path (merge {:d (str "M0 4C0 2 2 0 4 0H" (- c 4) "C" (- c 2) " 0 " c " 2 " c " 4V36H0V4Z")}
                   (fill-attrs theme :frame-device color))]
     [:g (fill-attrs theme :frame-detail color)
      [:circle {:cx 18 :cy 18 :r 6}]
      [:circle {:cx 34 :cy 18 :r 6}]
      [:circle {:cx 50 :cy 18 :r 6}]]]))

(defmethod frame-border :iphone-14 [object theme color]
  (let [r (get-in object [:data :rect])
        [d g] (device-dims object r)
        k (get-in frame/screen-insets [:iphone-14 :top])
        m (- (frame/corner-radii :iphone-14) (/ k 2))]
    [:g {:transform (device-transform object r)}
     [:rect (merge {:x (/ k 2) :y (/ k 2) :width (- d k) :height (- g k) :fill :none :stroke-width k :rx m :ry m}
                   (stroke-attrs theme :frame-device color))]
     [:rect (merge {:x 158 :y 37 :width 124 :height 36 :rx 18} (fill-attrs theme :frame-device color))]
     [:circle (merge {:cx 264 :cy 55 :r 14} (fill-attrs theme :frame-detail color))]
     [:rect (merge {:x 162 :y 41 :width 84 :height 28 :rx 14} (fill-attrs theme :frame-detail color))]]))

(defmethod frame-border :iphone-x [object theme color]
  (let [r (get-in object [:data :rect])
        [d g] (device-dims object r)]
    [:g {:transform (device-transform object r)}
     [:path (merge {:fill-rule :evenodd :clip-rule :evenodd
                    :d (str "M64 0C29 0 0 29 0 64V" (- g 64) "C0 " (- g 29) " 29 " g " 64 " g "H" (- d 64) "C" (- d 29) " " g
                            " " d " " (- g 29) " " d " " (- g 64) "V64C" d " 29 " (- d 29) " 0 " (- d 64) " 0H64ZM" (- d 130)
                            " 54H" (- d 294) "C" (- d 307) " 54 " (- d 318) " 43 " (- d 318) " 28C" (- d 318) " 26 " (- d 320)
                            " 24 " (- d 323) " 24H62C41 24 24 41 24 62V" (- g 62) "C24 " (- g 41) " 41 " (- g 24) " 62 "
                            (- g 24) "H" (- d 62) "C" (- d 41) " " (- g 24) " " (- d 24) " " (- g 41) " " (- d 24) " "
                            (- g 62) "V62C" (- d 24) " 41 " (- d 41) " 24 " (- d 62) " 24L" (- d 102) " 24C" (- d 105) " 24 "
                            (- d 107) " 26 " (- d 107) " 29C" (- d 107) " 43 " (- d 118) " 54 " (- d 131) " 54Z")}
                   (fill-attrs theme :frame-device color))]
     [:path (merge {:transform (str "translate(" (- d 239) " 27)")
                    :d "M76 4C76 7 74 9 71 9C69 9 67 7 67 4C67 2 69 0 71 0C74 0 76 2 76 4ZM3 1C2 1 0 3 0 4C0 6 2 8 3 8H49C51 8 53 6 53 4C53 3 51 1 49 1H3Z"}
                   (fill-attrs theme :frame-detail color))]]))

(defmethod frame-border :iphone-8 [object theme color]
  (let [r (get-in object [:data :rect])
        [d g] (device-dims object r)]
    [:g {:transform (device-transform object r)}
     [:path (merge {:fill-rule :evenodd :clip-rule :evenodd
                    :d (str "M" (- d 76) " " g "C" (- d 7) " " g " " d " " (- g 59) " " d " " (- g 75) "V74C" d " 15 "
                            (- d 40) " 0 " (- d 74) " 0H75C23 0 0 31 0 74V" (- g 75) "C0 " (- g 49) " 7 " g " 75 " g "H"
                            (- d 76) "ZM" (- d 24) " 108H24V" (- g 112) "H" (- d 24) "V108Z")}
                   (fill-attrs theme :frame-device color))]
     [:circle (merge {:cx (- d 280) :cy 57 :r 7} (fill-attrs theme :frame-detail color))]
     [:circle (merge {:cx (- d 212) :cy 29 :r 5} (fill-attrs theme :frame-detail color))]
     [:rect (merge {:x (- d 250) :y 54 :width 76 :height 6 :rx 3 :ry 3} (fill-attrs theme :frame-detail color))]
     [:circle (merge {:cx (- d 212) :cy (- g 63) :r 32 :fill :none :stroke-width 4} (stroke-attrs theme :frame-detail color))]]))

(defmethod frame-border :ipad [object theme color]
  (let [r (get-in object [:data :rect])
        [d g] (device-dims object r)]
    [:g {:transform (device-transform object r)}
     [:path (merge {:fill-rule :evenodd :clip-rule :evenodd
                    :d (str "M50 0C22 0 0 22 0 50V" (- g 50) "C0 " (- g 22) " 22 " g " 50 " g "H" (- d 50) "C" (- d 22) " " g
                            " " d " " (- g 22) " " d " " (- g 50) "V50C" d " 22 " (- d 22) " 0 " (- d 50) " 0H50ZM" (- d 56)
                            " 112H56V" (- g 112) "H" (- d 56) "V112Z")}
                   (fill-attrs theme :frame-device color))]
     [:circle (merge {:cx (- d 440) :cy 58 :r 7} (fill-attrs theme :frame-detail color))]
     [:circle (merge {:cx (- d 440) :cy (- g 53) :r 26 :fill :none :stroke-width 4} (stroke-attrs theme :frame-detail color))]]))

(defmethod frame-border :android [object theme color]
  (let [r (get-in object [:data :rect])
        [d g] (device-dims object r)]
    [:g {:transform (device-transform object r)}
     [:path (merge {:fill-rule :evenodd :clip-rule :evenodd
                    :d (str "M5 23C0 33 0 45 0 69V" (- g 69) "C0 " (- g 45) " 0 " (- g 33) " 5 " (- g 23) "C9 " (- g 15) " 15 "
                            (- g 9) " 23 " (- g 5) "C33 " g " 45 " g " 69 " g "H" (- d 69) "C" (- d 45) " " g " " (- d 33) " "
                            g " " (- d 23) " " (- g 5) "C" (- d 15) " " (- g 9) " " (- d 9) " " (- g 15) " " (- d 5) " "
                            (- g 23) "C" d " " (- g 33) " " d " " (- g 45) " " d " " (- g 69) "V69C" d " 45 " d " 33 " (- d 5)
                            " 23C" (- d 9) " 15 " (- d 15) " 9 " (- d 23) " 5C" (- d 33) " 0 " (- d 45) " 0 " (- d 69)
                            " 0H69C45 0 33 0 23 5C15 9 9 15 5 23ZM41 60C29 60 20 69 20 81V" (- g 73) "C20 " (- g 61) " 29 "
                            (- g 52) " 41 " (- g 52) "H" (- d 41) "C" (- d 29) " " (- g 52) " " (- d 20) " " (- g 61) " "
                            (- d 20) " " (- g 73) "V81C" (- d 20) " 69 " (- d 29) " 60 " (- d 41) " 60H41Z")}
                   (fill-attrs theme :frame-device color))]
     [:circle (merge {:cx (- d 342) :cy 37 :r 7} (fill-attrs theme :frame-detail color))]
     [:rect (merge {:x (- d 274) :y 20 :width 148 :height 8 :rx 4 :ry 4} (fill-attrs theme :frame-detail color))]
     [:rect (merge {:x (- d 274) :y (- g 24) :width 148 :height 8 :rx 4 :ry 4} (fill-attrs theme :frame-detail color))]]))

(def ^:private watch-axes
  "The coordinates each path command takes. Original: pZc (whose :h is
  measured vertically)."
  {:c [:x :y :x :y :x :y] :m [:x :y] :l [:x :y] :v [:y] :h [:y] :z []})

(defn- stretched-path
  "Path `commands` drawn for a device of `base` size stretched to `rect`:
  coordinates in the first half keep their distance from the start, the rest
  from the end. Original: rZc with qZc."
  [base rect commands]
  (apply str
         (for [[cmd & nums] commands]
           (str (str/upper-case (name cmd))
                (str/join " " (map (fn [k axis]
                                     (let [dim (if (= :x axis) :width :height)
                                           m (get base dim) q (get rect dim)
                                           v (if (< k (/ m 2)) k (- q (- m k)))]
                                       (/ (js/Math.round (* v 100)) 100)))
                                   nums (watch-axes cmd)))))))

(def ^:private watch-outline
  [[:m 63.0211 6.49537] [:c 66.0141 5.18041 76.9991 0.354153 121.528 0] [:l 122.745 0.00729162]
   [:c 164.26 0.329351 175.781 5.672 177.875 6.78439] [:l 178.05 6.87729] [:c 183.702 9.87805 185.956 11.0747 187.419 20.411]
   [:c 187.72 22.3344 188.02 24.8034 188.365 27.649] [:l 188.365 27.6501] [:v 27.6503]
   [:c 189.713 38.7592 191.758 55.6066 197.321 68.1344] [:c 199.583 73.2289 203.48 77.7459 207.867 81.931]
   [:c 208.731 82.7551 209.583 83.4763 210.411 84.1255] [:c 220.218 89.9542 228.202 98.4538 233.406 108.666]
   [:c 240 121.608 240 138.55 240 172.433] [:v 258.833] [:c 240 292.716 240 309.658 233.406 322.599]
   [:c 228.059 333.093 219.776 341.778 209.596 347.616] [:c 209.028 348.088 208.451 348.597 207.867 349.153]
   [:c 203.48 353.339 199.583 357.855 197.321 362.95] [:c 191.86 375.247 189.945 391.116 188.542 402.741]
   [:l 188.542 402.742] [:c 188.15 405.994 187.797 408.914 187.419 411.331] [:c 187.341 411.828 187.27 412.321 187.2 412.81]
   [:c 185.708 423.189 184.511 431.516 122.746 431.995] [:l 121.528 432.002] [:c 55.7615 431.479 54.3237 423.248 52.7761 414.389]
   [:c 52.7164 414.047 52.6566 413.704 52.5928 413.361] [:c 52.156 411.008 51.7277 407.412 51.2188 403.14] [:l 51.2188 403.14]
   [:c 49.7295 390.635 47.5501 372.338 42.4452 362.45] [:c 39.9657 357.648 36.7838 353.092 32.0111 349.153]
   [:c 30.9922 348.313 30.0542 347.569 29.1897 346.901] [:c 19.5651 341.08 11.7269 332.673 6.59411 322.599]
   [:c 0 309.658 0 292.716 0 258.833] [:v 172.433] [:c 0 138.55 0 121.608 6.59411 108.666]
   [:c 11.4987 99.0406 18.8735 90.9367 27.9165 85.1566] [:c 29.1135 84.2515 30.4698 83.2029 32.0111 81.931]
   [:c 36.7838 77.9924 39.9657 73.4368 42.4452 68.6344] [:c 47.4976 58.8485 49.8435 40.5567 51.4028 28.3976] [:v 28.3976]
   [:c 51.9574 24.0738 52.4124 20.5255 52.8544 18.411] [:c 54.5391 10.3502 57.5928 8.88029 63.0176 6.49691]
   [:l 63.0211 6.49537] [:z]
   [:m 28 158.4] [:c 28 139.358 28 129.837 31.7058 122.564] [:c 34.9655 116.167 40.1668 110.965 46.5643 107.706]
   [:c 53.8373 104 63.3582 104 82.4 104] [:h 157.6] [:c 176.642 104 186.163 104 193.436 107.706]
   [:c 199.833 110.965 205.035 116.167 208.294 122.564] [:c 212 129.837 212 139.358 212 158.4] [:v 273.6]
   [:c 212 292.642 212 302.163 208.294 309.436] [:c 205.035 315.833 199.833 321.035 193.436 324.294]
   [:c 186.163 328 176.642 328 157.6 328] [:h 82.4] [:c 63.3582 328 53.8373 328 46.5643 324.294]
   [:c 40.1668 321.035 34.9655 315.833 31.7058 309.436] [:c 28 302.163 28 292.642 28 273.6] [:v 158.4] [:z]])

(def ^:private watch-screen
  [[:m 34.773 91.385] [:c 43.7773 86.5662 54.2019 84 78.8316 84] [:h 161.168] [:c 185.798 84 196.223 86.5662 205.227 91.385]
   [:c 214.231 96.2037 219.804 101.283 224.62 110.293] [:c 229.436 119.303 232 130.233 232 154.879] [:v 277.121]
   [:c 232 298.206 229.933 311.701 225.118 320.711] [:c 220.302 329.721 213.733 336.294 204.729 341.113]
   [:c 195.725 345.932 185.798 348 161.168 348] [:h 78.8316] [:c 54.2019 348 44.275 345.932 35.2708 341.113]
   [:c 26.2665 336.294 19.6977 329.721 14.8822 320.711] [:c 10.0667 311.701 8 298.189 8 277.121] [:v 154.879]
   [:c 8 130.233 10.5645 119.303 15.38 110.293] [:c 20.1955 101.283 25.7688 96.2037 34.773 91.385] [:z]
   [:m 31.7058 122.564] [:c 28 129.837 28 139.358 28 158.4] [:v 273.6] [:c 28 292.642 28 302.163 31.7058 309.436]
   [:c 34.9655 315.833 40.1668 321.035 46.5643 324.294] [:c 53.8373 328 63.3582 328 82.4 328] [:h 157.6]
   [:c 176.642 328 186.163 328 193.436 324.294] [:c 199.833 321.035 205.035 315.833 208.294 309.436]
   [:c 212 302.163 212 292.642 212 273.6] [:v 158.4] [:c 212 139.358 212 129.837 208.294 122.564]
   [:c 205.035 116.167 199.833 110.965 193.436 107.706] [:c 186.163 104 176.642 104 157.6 104] [:h 82.4]
   [:c 63.3582 104 53.8373 104 46.5643 107.706] [:c 40.1668 110.965 34.9655 116.167 31.7058 122.564] [:z]])

(defmethod frame-border :apple-watch [object theme color]
  (let [{:keys [x y] :as r} (get-in object [:data :rect])
        base (frame/frame-sizes :apple-watch)]
    [:g {:transform (str "translate(" x " " y ")")}
     [:path (merge {:d (stretched-path base r watch-outline) :fill-rule :evenodd} (fill-attrs theme :frame-device-alt color))]
     [:path (merge {:d (stretched-path base r watch-screen) :fill-rule :evenodd} (fill-attrs theme :frame-device color))]]))

(defn- frame-bg
  "The screen's background. Original: frame-bg (nQm)."
  [object theme color]
  (merge (frame/content-rect object)
         (when (= :iphone-14 (frame/frame-type object))
           (let [c (frame/iphone-14-screen-radius)] {:rx c :ry c}))
         (fill-attrs theme :frame-bg color)))

(defmethod render-object :frame [object {:keys [theme dark-mode?]}]
  ;; A frame's name is its :text; the canvas draws it as the frame label
  ;; (KXh), so the label element's text stays empty.
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        plain? (contains? #{nil :plain} (frame/frame-type object))
        color (get-in object [:data :style :color] :white)
        [border-tok border] (color-of theme :frame-border color)
        [label-tok label] (color-of theme :bg :silver)
        name (get-in object [:data :text])
        label-w (max 16 (if (seq name) (js/Math.ceil (layout/measure name 13)) 0))
        content [:g.content
                 [:g [:g [:g [:g nil nil
                              [:text {:hover-props {} :data-fill label-tok :fill label}
                               [:tspan {:x x :y (+ y 12.5) :font-family layout/font-family :font-size 13
                                        :font-style :normal :font-weight :normal}
                                ""]]]]]]]
        images (filter :image-paths (get frame/frame-images (frame/frame-type object)))]
    (update object :data merge
            {:gfx (cond
                    ;; Original: the :plain border ($Zc), filled (ix) or outlined.
                    (and plain? (frame/filled? object))
                    [:rect (merge (get-in object [:data :rect]) (fill-attrs theme :frame-bg color))]
                    plain?
                    [:rect.border {:x x :y y :width width :height height :rx 3 :fill :none :stroke-width 2
                                   :data-stroke border-tok :stroke border}]
                    :else [:g [:rect (frame-bg object theme color)]])
             :overlay-gfx (-> (into [:g] (map #(frame-image object % dark-mode?)) images)
                              (conj content (frame-border object theme color)))
             :text-anchor {:x x :y (- y 16)}
             :text-rect {:x x :y (- y 16) :width label-w :height 16}})))

;; ---------------------------------------------------------------------------
;; Mind maps

(defn mindmap-level-style
  "Font size and padding of a mind map node at `level`."
  [level]
  (case level
    0 {:font-size 27 :px 20 :py 18}
    1 {:font-size 21 :px 9 :py 4}
    {:font-size 18 :px 9 :py 0}))

(defmethod render-object :mindmap [object {:keys [theme]}]
  ;; The node's size and text. A child's branch line (the second element of
  ;; its :g.mindmap) and every node's :container-rect come from the map's
  ;; layout (board.mindmap.layout), which runs after a node changes.
  ;; TODO(port): node colors and decorations other than the root's box, icons,
  ;; links, vertical layouts and left sides.
  (let [{:keys [x y]} (get-in object [:data :rect])
        level (get-in object [:data :level] 0)
        {:keys [font-size px py]} (mindmap-level-style level)
        lh (layout/line-height font-size)
        laid-out (lay-out object font-size nil)
        lines (mapcat second laid-out)
        tw (layout/text-width lines)
        th (* lh (max 1 (count lines)))
        w (+ tw (* 2 px))
        h (+ th (* 2 py))
        r {:x x :y y :width w :height h}
        [bg-tok bg] (color-of theme :bg :white)
        text-col (color-of theme :text :white)
        local {:x px :y py :width tw :height th}
        ;; A vertical map centres its nodes' text.
        vertical? (= :vertical (or (get-in object [:data :style :layout]) (get-in object [:data :inherited-style :layout])))
        content-gfx (text-gfx laid-out py font-size
                              (if vertical? (fn [{:keys [width]}] (/ (- w width) 2)) (constantly px))
                              text-col)]
    (-> object
        (update-in [:data :content]
                   (fn [content]
                     (reduce (fn [content [id _]] (update content id assoc :rect local :text-rect local))
                             content (filter (comp seq second) laid-out))))
        (update :data merge
                {:rect r
                 :text-rect {:x (+ x px) :y (+ y py) :width tw :height th}}
                (if (zero? level)
                  {:container-rect (or (get-in object [:data :container-rect]) r)
                   :rgfx [:g nil
                          [:rect {:x 0 :y 0 :width w :height h :rx 6 :ry 6 :data-fill bg-tok :fill bg}]
                          nil nil
                          content-gfx]}
                  {:rgfx [:g.mindmap (get-in object [:data :rgfx 1]) (get-in object [:data :rgfx 2]) nil nil content-gfx]})))))
