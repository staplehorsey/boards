(ns board.object.render
  "Rendering an object's :gfx (and the text rects it lays out) from its data.
  Original: the render-object multimethod ($W.eL) and its per-type renderers
  (sticky n2d, shape tUe, text …; main.js:461469, 469112, 469571), which lay
  text out with the original's text engine (zO/hicmap). This reproduces their
  output for paragraphs and lists of marked text.
  TODO(port): links, mentions, the other shape types, and every other
  object type."
  (:require ["/geom/unipath.js" :as unipath]
            [board.text.layout :as layout]
            [clojure.string :as str]
            [red.color :as color]
            [editor.core.model.nodes :as nodes]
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

(defn- strike-through
  "The line through a struck run, 2px thick across the middle of its line
  (in a checked checklist item, without the mark's empty slot).
  Original: NOm (board.editor.gfx.render)."
  [x width line-top lh [data-fill fill] & [checked?]]
  (let [line [:rect {:class :line-through :x x :y (+ line-top (/ lh 2) 1) :width width :height 2
                     :data-fill data-fill :fill fill :hover-props {}}]]
    (if checked? [:g line] [:g nil line])))

(defn- rounded-rect-d
  "SVG path data of a rect with corners of radius `r`, as the text engine
  draws element backgrounds. Original: DZc (with its first corner a line)."
  [x0 y0 x1 y1 r]
  (let [p (fn [x y] (str x " " y " "))
        h (/ r 2)]
    (str "M " (p (- x1 r) y0) "L " (p x1 (+ y0 r))
         "L " (p x1 (- y1 r)) "C " (p x1 (- y1 h)) " " (p (- x1 h) y1) " " (p (- x1 r) y1)
         "L " (p (- x1 r) y1) "L " (p (+ x0 r) y1) "C " (p (+ x0 h) y1) " " (p x0 (- y1 h)) " " (p x0 (- y1 r))
         "L " (p x0 (- y1 r)) "L " (p x0 (+ y0 r)) "C " (p x0 (+ y0 h)) " " (p (+ x0 h) y0) " " (p (+ x0 r) y0)
         "L " (p (+ x0 r) y0) "L " (p (- x1 r) y0) "C " (p (- x1 h) y0) " " (p x1 (+ y0 h)) " " (p x1 (+ y0 r))
         "L " (p x1 (+ y0 r)) "z")))

(defn- color-name [tok] (second (str/split tok #"/")))

(defn- run-background
  "The box behind inline code (its border and its fill) or highlighted text.
  Original: cUc, drawing the elements' CSS backgrounds (yD)."
  [ms x width y font-size data-fill]
  (cond
    (contains? ms :code)
    (let [c (* 0.85 font-size)
          x1 (- (+ x width) 1)
          y0 (- y (js/Math.round (* 0.9586 c)) 3)
          y1 (+ y (js/Math.round (* 0.2614 c)) 3)
          inner (rounded-rect-d (inc x) (inc y0) (dec x1) (dec y1) 1)]
      [:g [:g [:path {:d (str (rounded-rect-d x y0 x1 y1 2) " " inner) :fill-rule :evenodd
                      :data-fill (str "code-border/" (color-name data-fill)) :fill "oklch(0% 0 248 / 10%)"}]
           [:path {:d inner :hover-props nil
                   :data-fill (str "code-bg/" (color-name data-fill)) :fill "oklch(90% 0.014 248 / 50%)"}]]])
    (contains? ms :highlight)
    [:g [:g nil [:path {:d (rounded-rect-d x (- y (js/Math.round (* 0.8148 font-size))) (+ x width)
                                           (+ y (js/Math.round (* 0.1852 font-size))) 0)
                        :hover-props nil
                        :data-fill (str "highlight-bg/" (color-name data-fill)) :fill "oklch(84% 0.141306 89 / 35%)"}]]]))

(defn- run-gfx
  "One run of text: its background, decorations and text, in a group for
  each of its marks (the innermost mark's group outermost). Original: the
  :text element-gfx (board.editor.gfx.render) and mark-container-fn (OOm).
  TODO(port): links (:a)."
  [{:keys [text marks ids width]} block-key x y line-top lh font-size [data-fill fill :as col]]
  (let [ms (set (map nodes/mark-key marks))
        run [:g (run-background ms x width y font-size data-fill)
             (cond (contains? ms :s) (strike-through x width line-top lh col)
                   (contains? ms ::checked) (strike-through x width line-top lh col true))
             [:text {:hover-props {} :data-fill data-fill :fill fill}
              [:tspan (if (contains? ms :code)
                        {:x (+ x (:left layout/code-padding)) :y y :font-family layout/code-font-family :font-size (* font-size 0.85)
                         :font-style :normal :font-weight :normal}
                        {:x x :y y :font-family layout/font-family :font-size font-size
                         :font-style (if (contains? ms :i) :italic :normal)
                         :font-weight (if (contains? ms :b) :bold :normal)})
               text]]]]
    (reduce (fn [g id] [:g {:id (str block-key "-" id)} g]) run ids)))

(defn- text-line
  "Original: the per-line hiccup of the text engine: the line's runs, each
  marked run in groups with ids from its block's key."
  [{:keys [runs idx tag]} x y line-top font-size fill]
  (let [block-key (first (str/split (str idx) #"/"))
        lh (layout/line-height font-size)]
    (into [:g]
          (map (fn [run]
                 (let [g (run-gfx run block-key (+ x (:x run)) y line-top lh font-size fill)]
                   (if (#{:ul :ol :checklist} tag) [:g g] g))))
          runs)))

(def ^:private list-tags #{:ul :ol :checklist})

(def ^:private checkmark-d
  "The tick of a checked checklist box (in an 18x18 view box)."
  "M7.05246 12.703L4.71542 10.6327C4.32275 10.2848 4.26832 9.69092 4.59149 9.27785C4.94407 8.82589 5.60426 8.76563 6.03313 9.14566L7.64267 10.5715L11.8624 5.36868C12.2043 4.94686 12.8205 4.87688 13.2479 5.21123C13.6867 5.55432 13.7589 6.18998 13.4082 6.62249L8.53443 12.632C8.19279 13.0529 7.57658 13.1229 7.14892 12.7895C7.11442 12.7623 7.08235 12.7331 7.05246 12.703Z")

(defn- checked-item
  "A checked checklist block: struck through, in the text color at half
  opacity (the :color-checklist-done-text and -bg colors)."
  [{:keys [lines] :as b} [tok col]]
  (let [col' [(str "text/" (color-name tok) "/0.5") (color/with-alpha col 0.5)]]
    [(assoc b :lines (mapv (fn [line] (update line :runs (fn [runs] (mapv #(update % :marks (fnil conj []) ::checked) runs)))) lines))
     col']))

(defn- list-marker
  "What goes before a list block's first line, `text-x` being where its
  text starts: a bullet (round, hollow or square by nesting level), its
  number or a checkbox, filled and ticked once checked. Original: Y1b
  (bullets), f2b and the :checklist element gfx (checkboxes) and the
  ordered list counter of the text engine."
  [{:keys [tag number level checked?]} text-x y font-size [tok col]]
  (let [{:keys [lh spacing checkmark check-border check-radius]} (layout/size-metrics font-size)
        base (layout/baseline font-size)]
    (case tag
      :ul (let [b 6
                attrs {:x (+ text-x (js/Math.round (* -0.5 (+ spacing b))) -0.5)
                       :y (+ y (js/Math.round (* 0.5 (- lh b))) -0.5) :width b :height b
                       :data-stroke tok :stroke col :stroke-width 1}]
            [:rect (case (mod level 3)
                     0 (assoc attrs :rx (/ b 2) :data-fill tok :fill col)
                     1 (assoc attrs :rx (/ b 2) :fill "rgba(0,0,0,0)")
                     (assoc attrs :rx nil :data-fill tok :fill col))])
      :ol [:text {:data-fill tok :fill col :font-family layout/font-family :font-size font-size :font-style :normal
                  :font-weight :normal :text-anchor :end :x (- text-x 8) :y (+ y base)}
           (str (or number 1) ".")]
      :checklist (let [x (- text-x (* 0.5 spacing) (* 0.5 checkmark))
                       top (+ y (* 0.5 lh) (* -0.5 checkmark))
                       box {:x x :y top :width checkmark :height checkmark}]
                   (if checked?
                     [:g
                      [:rect (assoc box :rx check-radius :data-fill tok :fill col)]
                      [:svg (assoc box :view-box "0 0 18 18")
                       [:path {:fill "#FFFFFF" :d checkmark-d}]]]
                   [:g
                    [:rect {:fill "rgba(0,0,0,0)" :width (- checkmark (* 2 check-border)) :height (- checkmark (* 2 check-border))
                            :x (+ x check-border) :y (+ top check-border)}]
                    [:rect {:data-stroke (str "text/" (second (str/split tok #"/"))) :fill :none
                            :height (- checkmark check-border) :width (- checkmark check-border)
                            :rx (- check-radius (/ check-border 2)) :ry (- check-radius (/ check-border 2))
                            :stroke col :stroke-width check-border
                            :x (+ x (/ check-border 2)) :y (+ top (/ check-border 2))}]]))
      nil)))

(defn- group-items
  "List items (with their :gfx) at nesting `level` and deeper: deeper runs
  of items go in a group of their own, as the editor nests their lists."
  [items level]
  (loop [out [] items items]
    (if-let [it (first items)]
      (if (> (:level it) level)
        (let [[deeper more] (split-with #(> (:level %) level) items)]
          (recur (conj out (into [:g] (group-items deeper (inc level)))) more))
        (recur (conj out (:gfx it)) (rest items)))
      out)))

(defn text-gfx
  "[:g.content …] for laid-out blocks (see `lay-out`); `line-x` gives a
  line's x, lines start at `top`. Paragraphs are in a group each,
  consecutive list blocks of one kind in one group, nested by level."
  [laid-out top font-size line-x fill]
  (let [lh (layout/line-height font-size)
        base (layout/baseline font-size)
        items (second
               (reduce (fn [[y out] b]
                         (let [[{:keys [lines tag indent] :as b} fill] (if (and (= :checklist (:tag b)) (:checked? b))
                                                                         (checked-item b fill)
                                                                         [b fill])
                               lines-gfx (map-indexed (fn [i line]
                                                        (text-line line (+ (line-x line) indent) (+ y (* i lh) base) (+ y (* i lh)) font-size fill))
                                                      lines)]
                           [(+ y (* lh (count lines)))
                            (conj out (assoc b :gfx (if-let [m (list-marker b (+ (line-x (first lines)) indent) y font-size fill)]
                                                      [:g m (into [:g] lines-gfx)]
                                                      (into [:g] lines-gfx))))]))
                       [top []]
                       laid-out))]
    (into [:g.content]
          (mapcat (fn [run]
                    (if (list-tags (:tag (first run)))
                      [(into [:g] (group-items run 0))]
                      (map (fn [b] [:g (:gfx b)]) run))))
          (partition-by (fn [b] (if (list-tags (:tag b)) (:tag b) (gensym))) items))))

(defn lay-out
  "The blocks of `object` laid out: [{:id :tag :level :indent :number
  :lines}], :indent being how far the text is indented (in px). Numbered
  blocks count up through each run of them at their level."
  [object font-size max-width]
  (let [spacing (:spacing (layout/size-metrics font-size))
        bs (blocks object)
        numbers (peek (reduce (fn [[counters prev out] [id b]]
                                  (let [level (:indent b 0)]
                                    (if (= :ol (:tag b))
                                      (let [counters (if (= :ol (:tag prev)) counters [])
                                            counters (vec (take (inc level) (concat counters (repeat 0))))
                                            counters (update counters level inc)]
                                        [counters b (assoc out id (nth counters level))])
                                      [[] b out])))
                                [[] nil {}] bs))]
    (for [[id block] bs
          :let [level (:indent block 0)
                indent (* spacing (+ level (if (list-tags (:tag block)) 1 0)))]]
      {:id id :tag (:tag block) :level level :indent indent :number (numbers id) :checked? (:checked? block)
       :lines (mapv #(assoc % :idx (:idx block) :tag (:tag block) :indent indent)
                    (layout/lay-out-block (:content block) font-size (some-> max-width (- indent))))})))

(defn has-text? [object] (some (comp seq layout/block-text val) (get-in object [:data :content])))

(defmulti render-object
  "`object` with :gfx and text rects rendered. `ctx` is {:theme :user-id}."
  (fn [object _ctx] (object-type object)))

(defmethod render-object :default [object _] object)

;; ---------------------------------------------------------------------------
;; Sticky notes

(def sticky-font-sizes {:xs 13 :s 15 :m 18 :l0 21 :l1 27 :l2 22})

(def ^:private sticky-sizes "Smallest first. Original: mxb." [:xs :s :m :l0 :l1 :l2])

(defn- sticky-pad
  "Padding grows with the note (6% of its width, 4 to 20px); an autosized
  note pads as at 240px. Original: the :simple-note padding (mL)."
  [object]
  (-> (* 0.06 (if (get-in object [:data :autosize]) 240 (get-in object [:data :rect :width]))) js/Math.ceil (max 4) (min 20)))

(defn- autosize-text
  "`object` with the largest text size its text fits in at (from :l1, or
  :l2 for a note 350px wide or more): a size smaller while the text runs
  past the bottom of the note. Original: n2d with k2d."
  [object]
  (let [{:keys [width height]} (get-in object [:data :rect])
        autosize? (get-in object [:data :autosize])
        pad (sticky-pad object)
        box-w (- (if autosize? 240 (max width 48)) (* 2 pad))
        box-h (- (if autosize? 240 (max height 48)) (* 2 pad))
        fits? (fn [size]
                (let [fs (sticky-font-sizes size)
                      lines (reduce + (map (comp count :lines) (lay-out object fs box-w)))]
                  (<= (* lines (layout/line-height fs)) box-h)))
        start (if (or autosize? (< width 350)) :l1 :l2)
        size (loop [size start]
               (let [smaller (last (take-while #(not= % size) sticky-sizes))]
                 (if (and smaller (not (fits? size))) (recur smaller) size)))]
    (assoc-in object [:data :style :font-size] size)))

(declare render-sticky)

(defmethod render-object :simple-note [object ctx]
  (render-sticky (cond-> object (get-in object [:data :style :autosize-text?]) autosize-text) ctx))

(defn- render-sticky [object {:keys [theme]}]
  (let [{:keys [x y width height] :as r} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :dark-purple)
        font-size (get sticky-font-sizes (get-in object [:data :style :font-size] :l1) 27)
        [fill-tok fill] (color-of theme :sticky-fill color)
        [_ outline :as outline-col] (color-of theme :sticky-outline color)
        text-col (color-of theme :sticky-text color)
        pad (sticky-pad object)
        laid-out (lay-out object font-size (- width (* 2 pad)))
        lh (layout/line-height font-size)
        tx (+ x pad)
        ty (+ y pad)
        block-w (fn [lines] (+ (:indent (first lines) 0) (layout/text-width lines)))
        text-rect {:x tx :y ty :width (reduce max 0 (map (comp block-w :lines) laid-out))
                   :height (* lh (reduce + (map (comp count :lines) laid-out)))}
        author (get-in object [:data :author-id])
        show-author? (and (get-in object [:data :style :show-author?]) author (has-text? object))]
    (-> object
        (assoc-in [:data :text-rect] text-rect)
        ;; A checklist block's box is a hitbox (clicking it checks the item,
        ;; board.canvas.events/hitbox-mouse-up).
        (assoc-in [:data :hitboxes]
                  (some->> (second (reduce (fn [[y out] {:keys [id lines tag indent]}]
                                             [(+ y (* lh (count lines)))
                                              (cond-> out
                                                (= :checklist tag)
                                                (conj (let [{:keys [spacing checkmark]} (layout/size-metrics font-size)]
                                                        {:box {:x (- (+ tx indent) (* 0.5 spacing) (* 0.5 checkmark))
                                                               :y (- (+ y (* 0.5 lh)) (* 0.5 checkmark))
                                                               :width checkmark :height checkmark}
                                                         :element {:block-id id :id nil :tag :checklist}})))])
                                           [ty []] laid-out))
                           seq
                           (apply list)))
        (update-in [:data :content]
                   (fn [content]
                     (first
                      (reduce (fn [[content y] {:keys [id lines]}]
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

(defonce ^:private precise-paths
  ;; The full-precision Unipath behind a stored (rounded) path, which the
  ;; original draws its path data from.
  (js/WeakMap.))

(defn path-d
  "SVG path data of shape path `p`: from its full-precision Unipath when it
  has one, as the original draws it (toSVGPathData)."
  [p]
  (if-let [^js u (.get precise-paths p)]
    (.toSVGPathData u)
    (paper/path-data p 5)))

(defn- rounded-polygon-path
  "The closed polygon through `points` with each corner rounded by `r`.
  Original: roundCorners (krb) on Unipath."
  [points r]
  (let [^js u (.roundCorners (unipath/Unipath.fromPoints (into-array (map (fn [[x y]] #js {:x x :y y}) points)) true) r)
        p (paper/from-json (js/JSON.stringify (unipath/toPaperJSON u 5)))]
    (.set precise-paths p u)
    p))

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
        lines (mapcat :lines laid-out)
        lh (layout/line-height shape-font-size)
        text-h (* lh (count lines))
        cx (+ x (/ width 2))
        top (shape-text-top object text-h)
        path (shape-path object)
        d (path-d path)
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
        lines (mapcat :lines laid-out)
        r {:x x :y y :width (if fixed? width (layout/text-width lines))
           :height (* (layout/line-height text-font-size) (count lines))}]
    (-> object
        (assoc-in [:data :rect] r)
        (assoc-in [:data :text-rect] r)
        (assoc-in [:data :gfx] (text-gfx laid-out y text-font-size (constantly x) text-col)))))

(defn text-of [object] (str/join "\n" (map (comp layout/block-text val) (blocks object))))

;; ---------------------------------------------------------------------------
;; Sections

(defmethod render-object :frame [object {:keys [theme]}]
  ;; A frame's name is its :text; the canvas draws it as the frame label
  ;; (KXh), so the label element's text stays empty.
  ;; TODO(port): drawing the frame label, other frame types.
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :light-gray)
        [border-tok border] (color-of theme :frame-border color)
        [label-tok label] (color-of theme :bg :silver)
        name (get-in object [:data :text])
        label-w (max 16 (if (seq name) (js/Math.ceil (layout/measure name 13)) 0))]
    (update object :data merge
            {:gfx [:rect.border {:x x :y y :width width :height height :rx 3 :fill :none :stroke-width 2
                                 :data-stroke border-tok :stroke border}]
             :overlay-gfx [:g
                           [:g.content
                            [:g [:g [:g [:g nil nil
                                         [:text {:hover-props {} :data-fill label-tok :fill label}
                                          [:tspan {:x x :y (+ y 12.5) :font-family layout/font-family :font-size 13
                                                   :font-style :normal :font-weight :normal}
                                           ""]]]]]]]
                           nil]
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
        lines (mapcat :lines laid-out)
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
                     (reduce (fn [content {:keys [id]}] (update content id assoc :rect local :text-rect local))
                             content (filter (comp seq :lines) laid-out))))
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
