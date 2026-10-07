(ns board.wireframe.element.decor
  "The wireframe components that stand for content: placeholder text
  (:w-lorem, as words or as blocks), overlays (:w-overlay), maps
  (:w-pattern, a pattern of streets) and annotations (:w-annotation, a note
  with an arrow; it can have an icon in a square before its text). Original:
  the renderers of K3, E3, p_ and h0 (main.js:506181-506330, 351292-351470,
  257870-257990, 469383).
  The Text component offers every text size."
  (:require [board.canvas.draw :as canvas-draw]
            [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.hover.state :as hover]
            [board.object.model :as object-model]
            [board.object.model.move :as move-model]
            [board.object.render :as render]
            [board.resize.state :as resize]
            [board.text.layout :as layout]
            [board.text.state :as text]
            [board.tool.views :as tool-views]
            [board.wireframe.annotation.state]
            [board.wireframe.divider.state]
            [board.wireframe.element.kit :as kit]
            [board.wireframe.element.lorem-text :as lorem-text]
            [board.wireframe.element.objects :as objects]
            [geom.paper :as paper]
            [clojure.string :as str]
            [geom.rect :as rect]
            [red.canvas.draw :as draw]))

;; ---------------------------------------------------------------------------
;; New objects

;; The Text component takes every text size (its list is $xm: smallest to 8XL).
(defmethod text/supported-text-sizes :w-lorem [_] [:xs :s :m :l0 :l1 :l2 :l3 :l4 :l5 :l6 :l7 :l8])

(defmethod add/new-object-data :w-lorem [{:keys [element]} _]
  (cond-> {:object-type :w-lorem :style {:font-size :m :text-align :left :vertical-align :top}
           :rect {:width 300 :height 100} :v 91}
    (= :block-font element) (assoc :mode :block)))

(defmethod add/new-object-data :w-overlay [_ _]
  {:object-type :w-overlay :rect {:width 240 :height 168} :original-rect {:width 240 :height 168} :v 91})

;; An overlay is dragged out from the press, over what it covers (a frame, say).
(defmethod add-views/starts-at-press? :w-overlay [_] true)

(defmethod add/new-object-data :w-pattern [_ _]
  {:object-type :w-pattern :rect {:width 240 :height 168} :v 91})

(defmethod add/new-object-data :w-annotation [{:keys [element]} _]
  {:object-type :w-annotation :autosize true :content (objects/text-block element nil)
   :style {:color :purple :deco :outline} :hitboxes nil :ref-item-deps nil
   :rect {:width 50 :height 50} :v 91})

;; The placeholder is the box 20px left of the pointer, which is the arrow's tip.
(defmethod add/position-placeholder :w-annotation [object pos]
  (let [r (get-in object [:data :rect])]
    (merge r {:x (- (:x pos) 20 (:width r)) :y (- (:y pos) (/ (:height r) 2))})))

(defmethod add/snapped-placeholder-rect :w-annotation [db vk object pos]
  (add/position-placeholder object (add/snap-point db vk pos (:item-id object))))

(defmethod add-views/edit-on-add? :w-annotation [_] true)

;; An annotation and a line have placing events of their own.
(defmethod add-views/start-event :w-annotation [_] :board.wireframe.annotation.state/add-start)
(defmethod add-views/finish-event :w-annotation [_] :board.wireframe.annotation.state/add-finish)
(defmethod add-views/finish-event :w-divider [_] :board.wireframe.divider.state/add-finish)


(doseq [t [:w-lorem :w-overlay :w-pattern :w-annotation :w-cross]]
  (defmethod tool-views/tool-mouse-move t [db _ vk info] (add-views/update-placeholder-pos db vk info))
  (defmethod tool-views/tool-mouse-leave t [db _ _ _] (add-views/preadd-leave-canvas db))
  (defmethod tool-views/tool-mouse-down t [_ vk e] (add-views/start-placement! vk e)))

;; ---------------------------------------------------------------------------
;; Text

(defn- text-lines
  "The first `n` lines of `n` paragraphs of the placeholder text from the
  paragraph `seed` on, wrapped at `width`; a blank line between paragraphs.
  Original: Pii and Rii."
  [seed n width px bold?]
  (let [paras (take n (drop seed (cycle lorem-text/paragraphs)))
        lines (binding [layout/*style* (when bold? {:bold? true})]
                (mapcat (fn [p] (concat (map :text (layout/break-lines p px width)) [""])) paras))]
    (vec (take n lines))))

(defonce ^:private measure-ctx (delay (.getContext (js/document.createElement "canvas") "2d")))

(defn- raw-width
  "The width of `text` in the board font at `px`, as the browser measures it."
  [text px]
  (let [^js c @measure-ctx]
    (set! (.-font c) (str px "px " layout/font-family))
    (.-width (.measureText c text))))

(defn- block-line
  "A line of the placeholder text as blocks: one rect for each word."
  [line top x px]
  (let [space (raw-width " " px)
        h (- (layout/line-height px) 5)]
    (into [:g {:transform (str "matrix(1 0 0 1 0 " top ")")}]
     (second (reduce (fn [[off out] word]
                       (let [w (raw-width word px)]
                         [(+ off w space)
                          (cond-> out
                            (seq word) (conj [:rect {:x (+ x off 1) :y 1 :width (- w 2) :height h :rx 1 :ry 1}]))]))
                     [0 []] (str/split line #"\s"))))))

(defmethod render/render-object :w-lorem [object {:keys [theme]}]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        {:keys [font-size font-weight font-style text-align color] :or {font-size :m text-align :left color :default}}
        (get-in object [:data :style])
        px (get render/text-font-sizes font-size 18)
        line-height (layout/line-height px)
        block? (= :block (get-in object [:data :mode]))
        seed (or (get-in object [:data :seed]) (rand-int (count lorem-text/paragraphs)))
        height (max height line-height)
        n (js/Math.floor (/ height line-height))
        lines (text-lines seed n width px (= :bold font-weight))
        text (str/trim (apply str (map #(if (seq %) % "\n\n") lines)))
        shown (let [ls (vec (str/split-lines (str/replace (apply str (interpose "\n" lines)) #"\s+$" "")))] ls)
        [tok col] (kit/color-of theme (if block? :bg :text-col) color)
        attrs {:data-fill tok :fill col :font-family layout/font-family :font-size px
               :font-style (if (= :italic font-style) :italic :normal)
               :font-weight (if (= :bold font-weight) :bold :normal) :height height :width width :x x :xml-space :preserve
               :y y}
        base (layout/baseline px)
        [anchor line-x] (case text-align
                          :center [:middle (+ x (/ width 2))]
                          :right [:end (+ x width)]
                          [:start x])
        rect {:x x :y y :width width :height height}]
    (update object :data assoc
            :seed seed :text text :rect rect :text-rect rect
            :gfx (if block?
                   [:g (into [:g attrs] (map-indexed (fn [i l] (block-line l (+ y (/ (- line-height 18) 2) (* i line-height)) x px)) shown))]
                   [:g (into [:text attrs]
                             (map-indexed (fn [i l] [:tspan {:class "us-61798cdd" :key i :text-anchor anchor :x line-x
                                                             :y (js/Math.floor (+ y base (* i line-height)))}
                                                     l])
                                          shown))]))))

;; ---------------------------------------------------------------------------
;; Overlays and maps

(defmethod render/render-object :w-overlay [object {:keys [theme]}]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        [tok col] (kit/color-of theme :wf-overlay :default)]
    (assoc-in object [:data :gfx] [:rect {:x x :y y :width width :height height :data-fill tok :fill col}])))

(def ^:private tiles
  "The map's pattern: for each cell of a 9 by 9 grid, [rows columns] of the
  street block that starts there, or nil. Original: iji."
  [[[1 2] nil [1 1] [1 1] [1 1] [1 2] nil [1 1] [1 1]]
   [[1 1] [2 2] nil [2 1] [1 1] [1 1] [1 1] [2 2] nil]
   [[1 1] nil nil nil [1 1] [1 1] [1 1] nil nil]
   [[1 1] [1 1] [1 1] [1 2] nil [2 2] nil [1 1] [1 1]]
   [[1 2] nil [1 1] [1 1] [1 1] nil nil [1 2] nil]
   [[1 1] [1 1] [1 1] [1 1] [1 3] nil nil [1 1] [1 1]]
   [[2 2] nil [2 1] [1 1] [1 1] [1 1] [1 1] [2 1] [2 1]]
   [nil nil nil [1 1] [1 1] [1 2] nil nil nil]
   [[1 1] [1 1] [1 1] [1 2] nil [1 1] [1 1] [1 1] [1 1]]])

(def ^:private tile-size 360)

(defn- tile-rects
  "The blocks of a pattern tile at (`ox`, `oy`), in the fill `attrs`."
  [attrs ox oy]
  (for [[row cells] (map-indexed vector tiles)
        [col cell] (map-indexed vector cells)
        :when cell
        :let [[h w] cell]]
    [:rect (assoc attrs :x (+ ox (* col 40)) :y (+ oy (* row 40)) :width (- (* w 40) 8) :height (- (* h 40) 8))]))

(defn- pattern-sizes
  "The width of the part of the pattern past the map's own width and its
  height (the pattern is drawn turned 30 degrees)."
  [{:keys [width height]}]
  (let [g (+ height (* width 0.6))
        k (* g 0.9)
        half (/ g 2)
        q (- (+ half tile-size) (mod half tile-size))]
    {:extra q :height k}))

(defmethod render/render-object :w-pattern [object {:keys [theme]}]
  (let [{:keys [x y width height] :as rect} (get-in object [:data :rect])
        id (str (:item-id object))
        {:keys [extra height-k]} (let [{:keys [extra height]} (pattern-sizes rect)] {:extra extra :height-k height})
        ;; The map's colors follow its style's color. Original: fJ(gZl, lJ) with xlj.
        color (get-in object [:data :style :color] :default)
        [bg-tok bg] (kit/color-of theme :wf-pattern-bg color)
        [fg-tok] (kit/color-of theme :wf-pattern-fg color)
        clip (str "url(#" id "-clip)")
        ;; (The streets' css color is the light one whatever the theme: the token maps it.)
        fill {:data-fill fg-tok :fill "oklch(96% 0.00537 248)"}]
    (assoc-in object [:data :gfx]
              [:g [:defs [:clipPath {:id (str id "-clip")} [:rect rect]]]
               [:g {:clip-path clip}
                [:rect (merge rect {:clip-path clip :data-fill bg-tok :fill bg})]
                [:g [:defs [:pattern {:id (str id "-pattern") :x x :y y :width tile-size :height tile-size
                                      :pattern-units "userSpaceOnUse"}
                            (into [:g] (tile-rects fill 0 0))]]
                 [:rect {:x x :y y :width (+ width extra) :height height-k :fill (str "url(#" id "-pattern)")
                         :transform (str "rotate(-30 " x " " y ") translate(-" extra " 0)")}]]]])))

;; The map's streets are drawn straight onto the canvas: the stored gfx's
;; pattern fill is for exports. Original: the :w-pattern canvas draw (dRf).
(defmethod canvas-draw/draw-object :w-pattern [ctx object rect _deps flags _scale on-load]
  (when-let [{:keys [x y width height] :as r} (get-in object [:data :rect])]
    (let [gfx (get-in object [:data :gfx])
          bg (select-keys (second (nth (nth gfx 2) 2)) [:data-fill :fill])
          {:keys [extra] extra-height :height} (pattern-sizes r)
          cols (js/Math.ceil (/ (+ width extra) tile-size))
          rows (js/Math.ceil (/ extra-height tile-size))
          fg (select-keys (get-in gfx [2 3 1 1 2 1 1]) [:data-fill :fill])
          clip-id (str (:item-id object) "-clip")]
      (.translate ctx (- (:x rect)) (- (:y rect)))
      (draw/draw! ctx
                  [:g [:defs [:clipPath {:id clip-id} [:rect r]]]
                   [:g {:clip-path (str "url(#" clip-id ")")}
                    [:rect (merge r bg)]
                    (into [:g {:transform (str "rotate(-30 " x " " y ") translate(-" extra " 0)")}]
                          (for [row (range rows) col (range cols)
                                tile (tile-rects fg (+ x (* col tile-size)) (+ y (* row tile-size)))]
                            tile))]]
                  :on-load on-load :color-mapping (:color-mapping flags))
      ctx)))

;; ---------------------------------------------------------------------------
;; Annotations

(defn- r5 [v] (/ (js/Math.round (* v 100000)) 100000))

(defn- point-along
  "The point `d` from `a` on the way away from `b` (toward it when `d` is
  negative). Original: HZa."
  [[ax ay] [bx by] d]
  (let [len (js/Math.hypot (- ax bx) (- ay by))]
    (if (zero? len) [ax ay] [(+ ax (* d (/ (- ax bx) len))) (+ ay (* d (/ (- ay by) len)))])))

(defn- facing-side
  "Which side of `rect` an anchor point faces. Original: UTg."
  [{:keys [x y width height]} [px py]]
  (let [right (+ x width) bottom (+ y height)
        above (- y py) left (- x px) right-of (- px right) below (- py bottom)]
    (cond (pos? left) (cond (> above left) :top (> below left) :bottom :else :left)
          (pos? right-of) (cond (> above right-of) :top (> below right-of) :bottom :else :right)
          (pos? above) :top
          :else :bottom)))

(defn- nearest-on-segment [[ax ay] [bx by] [px py]]
  (let [dx (- bx ax) dy (- by ay) len2 (+ (* dx dx) (* dy dy))
        t (if (zero? len2) 0 (max 0 (min 1 (/ (+ (* (- px ax) dx) (* (- py ay) dy)) len2))))]
    [(+ ax (* t dx)) (+ ay (* t dy))]))

(defn- shaft-start
  "Where the arrow's shaft meets the box: the point of the side facing the
  anchor nearest to it, drawn towards that side's middle. Original: WTg."
  [{:keys [x y width height]} anchor]
  (let [inner {:x (+ x 4) :y (+ y 4) :width (- width 8) :height (- height 8)}
        {ix :x iy :y iw :width ih :height} inner
        [from to] (case (facing-side inner anchor)
                    :top [[ix iy] [(+ ix iw) iy]]
                    :bottom [[ix (+ iy ih)] [(+ ix iw) (+ iy ih)]]
                    :right [[(+ ix iw) iy] [(+ ix iw) (+ iy ih)]]
                    :left [[ix iy] [ix (+ iy ih)]])
        [nx ny :as near] (nearest-on-segment from to anchor)
        centre [(/ (+ (first from) (first to)) 2) (/ (+ (second from) (second to)) 2)]
        k (min 0.7 (/ (js/Math.hypot (- (first anchor) nx) (- (second anchor) ny)) 750))]
    [(+ nx (* k (- (first centre) nx))) (+ ny (* k (- (second centre) ny)))]))

(defn- arrow-head
  "The arrow's head: [tip back-left back-right]. Original: TTg."
  [anchor start]
  (let [base (point-along anchor start -9)
        tip (point-along anchor start -3)
        angle (js/Math.atan2 (- (second start) (second tip)) (- (first start) (first tip)))
        side (fn [deg] (let [a (+ angle (* (/ js/Math.PI 180) deg))]
                         [(+ (first base) (* 6 (js/Math.cos a))) (+ (second base) (* 6 (js/Math.sin a)))]))]
    [tip (side 80) (side -80)]))

(defn- arrow-geometry
  "The arrow's parts for a box `rect` and the tip `anchor`: the shaft's ends,
  the head's points and the collision path."
  [rect anchor]
  (let [start (shaft-start rect anchor)
        shaft-end (point-along anchor start -12)
        head (arrow-head anchor start)
        xs (map first head) ys (map second head)
        hx (- (apply min xs) 3) hy (- (apply min ys) 3)
        hw (+ (- (apply max xs) (apply min xs)) 6) hh (+ (- (apply max ys) (apply min ys)) 6)
        corner (fn [px py] [(r5 px) (r5 py)])]
    {:start start :shaft-end shaft-end :head head
     :collision-path (paper/compound
                      [(render/rounded-rect-path rect 3)
                       (paper/path [start anchor] false)
                       (paper/path [(corner hx hy) (corner (+ hx hw) hy) (corner (+ hx hw) (+ hy hh)) (corner hx (+ hy hh))]
                                   true)])}))

(defn- points-d [points]
  (apply str (map-indexed (fn [i [x y]] (str (if (zero? i) "M" "L") x "," y " ")) points)))

(def ^:private annotation-padding
  "How far the text of an annotation lies from its box's left, top, right and bottom, by size.
  Original: GTg."
  {:xs [8 9 8 9] :s [10 11 10 11] :m [12 13 12 13] :l0 [14 15 14 15] :l1 [18 20 18 20] :l2 [24 26 24 26]})

(def ^:private annotation-number-font
  "The size of the number of a numbered annotation, by size. Original: KTg."
  {:xs 18 :s 23 :m 27 :l0 32 :l1 41 :l2 54})

(defmethod render/render-object :w-annotation [object {:keys [theme]}]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        autosize? (get-in object [:data :autosize])
        color (get-in object [:data :style :color] :purple)
        ;; The text sits in the padding its size says; the box is at least a line and the padding high.
        ;; Original: ETg, GTg and MTg, by the size of the annotation.
        size (kit/size object)
        px (kit/text-size object)
        line (kit/line-height object)
        [pad-left pad-top pad-right pad-bottom] (get annotation-padding size)
        least (+ line pad-top pad-bottom)
        ;; An icon takes a square before the text (the icon, a line high, in its middle).
        ;; Original: QTg, RTg and PTg (with MTg, JTg).
        icon-name (get-in object [:data :icon-name])
        left-pad (if icon-name least pad-left)
        {:keys [laid-out] text-w :width text-h :height} (kit/laid-out-text object px (if autosize? (- 240 left-pad pad-right) (max 1 (- width left-pad pad-right))))
        ;; A numbered annotation has its number in a strip before the text.
        number (when (get-in object [:data :annotation-number?]) (get-in object [:data :annotation-number]))
        number-font (get annotation-number-font size)
        number-w (when number (binding [layout/*style* {:bold? true}] (layout/measure (str number) number-font)))
        w (cond number (if autosize? (if (zero? text-w) least (+ least text-w pad-right)) (max least width))
                autosize? (max least (+ text-w left-pad pad-right))
                :else (max least width))
        h (max least (+ text-h pad-top pad-bottom))
        ;; Typing grows the box to the left and about its middle: the arrow's
        ;; tip stays.
        x (+ x (- width w))
        y (if autosize? (+ y (/ (- height h) 2)) y)
        rect {:x x :y y :width w :height h}
        ;; The arrow's tip is where it was put (the original keeps it in :arrow-position, which
        ;; a pasted callout brings), else beside the box. Original: X5, CTg.
        stored (get-in object [:data :arrow-position])
        anchor (if (and (number? (:x stored)) (number? (:y stored)))
                 [(:x stored) (:y stored)]
                 [(+ x w 20) (+ y (/ h 2))])
        {:keys [start shaft-end head collision-path]} (arrow-geometry rect anchor)
        text-box {:x (if number (- (+ x w) pad-right text-w) (+ x left-pad)) :y (+ y pad-top) :width text-w :height text-h}
        fill? (= :fill (get-in object [:data :style :deco]))
        [stroke-tok stroke] (kit/color-of theme (if fill? :bg :stroke-outline) color)
        [fill-tok fill] (kit/color-of theme (if fill? :bg :fill-outline) color)
        [text-tok text-fill] (kit/color-of theme (if fill? :text-auto :text) color)
        icon-el (when-let [match (and icon-name (not number) (render/match-icon icon-name line :fill))]
                  (render/icon-gfx match {:x (+ x (/ (- least line) 2)) :y (+ y (/ (- least line) 2)) :size line :id (:item-id object)
                                          :color [text-tok text-fill]}))]
    (-> object
        (kit/with-block-rects laid-out text-box text-box)
        (update :data assoc
                :rect rect :text-rect text-box :number-text-rect {:width (if number (js/Math.ceil number-w) 0) :height line}
                :arrow-position (or stored {:x (first anchor) :y (second anchor)})
                :collision-path collision-path
                :gfx [:g
                      [:g
                       [:g {:data-fill stroke-tok :data-stroke stroke-tok :fill stroke :stroke stroke}
                        [:path {:d (points-d [start shaft-end]) :stroke-width 4 :stroke-linecap "square"}]
                        [:path {:d (str (points-d head) " z") :stroke-width 3 :stroke-linejoin "round"}]]
                       [:rect (cond-> (assoc rect :rx 3 :ry 3 :data-fill fill-tok :fill fill)
                                (not fill?) (assoc :data-stroke stroke-tok :stroke stroke :stroke-width 4))]
                       (when number
                         [:text {:class "always-visible" :data-fill text-tok :fill text-fill
                                 :font-family layout/font-family :font-size number-font :font-weight :bold :text-anchor :middle
                                 :x (+ x (/ least 2)) :y (+ y (/ h 2) (/ number-font 3))}
                          (str number)])
                       nil nil]
                      icon-el
                      (render/text-gfx laid-out (:y text-box) px (constantly (:x text-box))
                                       (kit/color-of theme (if fill? :text-auto :text) color))]))))

;; What an annotation covers is its box and the tip of its arrow. Original: the :w-annotation full-rect (wJ).
(defmethod object-model/full-rect :w-annotation [object]
  (when-let [{:keys [x y width height] :as r} (get-in object [:data :rect])]
    (let [tip (get-in object [:data :arrow-position] {:x (+ x width 20) :y (+ y (/ height 2))})]
      (rect/bounding-rect [r {:x (:x tip) :y (:y tip) :width 0 :height 0}]))))

;; A resized annotation keeps its size, no longer sized to its text.
(defmethod resize/on-resize :w-annotation [object] (update object :data dissoc :autosize))

;; Moving an annotation takes its arrow with it.
(defmethod move-model/translate-object :w-annotation [object {dx :x dy :y :as delta}]
  (let [moved ((get-method move-model/translate-object :default) object delta)
        {:keys [rect arrow-position]} (:data moved)
        arrow (when arrow-position (-> arrow-position (update :x + dx) (update :y + dy)))]
    (cond
      (nil? arrow) moved
      ;; The arrow is worked out again at its new place, as the original's render after a move does,
      ;; rather than moved with its rounded numbers.
      (and rect (get-in moved [:data :gfx]))
      (let [{:keys [start shaft-end head collision-path]} (arrow-geometry rect [(:x arrow) (:y arrow)])]
        (-> moved
            (assoc-in [:data :arrow-position] arrow)
            (assoc-in [:data :collision-path] collision-path)
            (assoc-in [:data :gfx 1 1 2 1 :d] (points-d [start shaft-end]))
            (assoc-in [:data :gfx 1 1 3 1 :d] (str (points-d head) " z"))))
      :else (assoc-in moved [:data :arrow-position] arrow))))

;; An annotation is hit on its box, near its arrow's shaft, or on its head.
;; Original: cUg with bUg.
(defn- distance-to-segment [[ax ay] [bx by] [px py]]
  (let [[nx ny] (nearest-on-segment [ax ay] [bx by] [px py])]
    (js/Math.hypot (- px nx) (- py ny))))

(defmethod hover/hit-object? :w-annotation [_ object {px :x py :y :as pos}]
  (let [{:keys [rect collision-path]} (:data object)
        [_ line head] (some-> collision-path paper/children-of)
        [start end] (some-> line paper/segments-of)
        head-points (some-> head paper/segments-of)]
    (boolean
     (or (some-> rect (rect/contains-point? pos))
         (and start end (<= (distance-to-segment start end [px py]) 6))
         (when (seq head-points)
           (let [xs (map first head-points) ys (map second head-points)]
             (and (<= (apply min xs) px (apply max xs)) (<= (apply min ys) py (apply max ys)))))))))
