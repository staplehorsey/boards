(ns board.object.render
  "Rendering an object's :gfx (and the text rects it lays out) from its data.
  Original: the render-object multimethod ($W.eL) and its per-type renderers
  (sticky n2d, shape tUe, text …; main.js:461469, 469112, 469571), which lay
  text out with the original's text engine (zO/hicmap). This reproduces their
  output for plain paragraphs.
  TODO(port): marks and rich text, lists, links, mentions, text autosize for
  stickies, the other shape types, and every other object type."
  (:require [board.text.layout :as layout]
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
  "Original: the per-line hiccup of the text engine."
  [{:keys [text]} x y font-size [data-fill fill]]
  [:g
   [:g nil nil
    [:text {:hover-props {} :data-fill data-fill :fill fill}
     [:tspan {:x x :y y :font-family layout/font-family :font-size font-size :font-style :normal :font-weight :normal}
      text]]]])

(defn- text-gfx
  "[:g.content …] for laid-out blocks: [[block-id lines] …]; `line-x` gives a
  line's x, lines start at `top`."
  [laid-out top font-size line-x fill]
  (let [lh (layout/line-height font-size)
        base (layout/baseline font-size)]
    [:g.content
     (into [:g]
           (second
            (reduce (fn [[y out] [_ lines]]
                      [(+ y (* lh (count lines)))
                       (conj out (into [:g] (map-indexed (fn [i line]
                                                           (text-line line (line-x line) (+ y (* i lh) base) font-size fill))
                                                         lines)))])
                    [top []]
                    laid-out)))]))

(defn- lay-out [object font-size max-width]
  (for [[id block] (blocks object)]
    [id (layout/break-lines (layout/block-text block) font-size max-width)]))

(defn- has-text? [object] (some (comp seq layout/block-text val) (get-in object [:data :content])))

(defmulti render-object
  "`object` with :gfx and text rects rendered. `ctx` is {:theme :user-id}."
  (fn [object _ctx] (object-type object)))

(defmethod render-object :default [object _] object)

;; ---------------------------------------------------------------------------
;; Sticky notes

(def ^:private sticky-padding 15)
(def ^:private sticky-font-sizes {:l1 27 :l2 22})

(defmethod render-object :simple-note [object {:keys [theme]}]
  (let [{:keys [x y width height] :as r} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :dark-purple)
        font-size (get sticky-font-sizes (get-in object [:data :style :font-size] :l1) 27)
        [fill-tok fill] (color-of theme :sticky-fill color)
        [_ outline :as outline-col] (color-of theme :sticky-outline color)
        text-col (color-of theme :sticky-text color)
        laid-out (lay-out object font-size (- width (* 2 sticky-padding)))
        lh (layout/line-height font-size)
        tx (+ x sticky-padding)
        ty (+ y sticky-padding)
        text-rect {:x tx :y ty :width (layout/text-width (mapcat second laid-out))
                   :height (* lh (reduce + (map (comp count second) laid-out)))}
        author (get-in object [:data :author-id])
        show-author? (and (get-in object [:data :style :show-author?]) author (has-text? object))]
    (-> object
        (assoc-in [:data :text-rect] text-rect)
        (update-in [:data :content]
                   (fn [content]
                     (first
                      (reduce (fn [[content y] [id lines]]
                                (let [h (* lh (count lines))
                                      r {:x tx :y y :width (layout/text-width lines) :height h}]
                                  [(update content id assoc :rect r :text-rect r) (+ y h)]))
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

(def ^:private corner 3)
(def ^:private handle 1.65685)

(defn rect-path
  "The rounded rect outline of a :rect shape."
  [{:keys [x y width height]}]
  (let [r corner h handle]
    (paper/path [[[(+ x r) y] [(- h) 0] [0 0]]
                 [[(+ x width (- r)) y] [0 0] [h 0]]
                 [[(+ x width) (+ y r)] [0 (- h)] [0 0]]
                 [[(+ x width) (+ y height (- r))] [0 0] [0 h]]
                 [[(+ x width (- r)) (+ y height)] [h 0] [0 0]]
                 [[(+ x r) (+ y height)] [0 0] [(- h) 0]]
                 [[x (+ y height (- r))] [0 h] [0 0]]
                 [[x (+ y r)] [0 0] [0 (- h)]]]
                true)))

(defn- rect-path-data
  "SVG path data of rect-path, as paper.js writes it."
  [{:keys [x y width height]}]
  (let [w (- width 6) hh (- height 6)]
    (str "M" (+ x 3) "," y "h" w "c1.65685,0 3,1.34315 3,3v" hh "c0,1.65685 -1.34315,3 -3,3h-" w
         "c-1.65685,0 -3,-1.34315 -3,-3v-" hh "c0,-1.65685 1.34315,-3 3,-3z")))

(def ^:private shape-font-size 18)
(def ^:private shape-padding 8)

(defmethod render-object :shape [object {:keys [theme]}]
  ;; TODO(port): shape types other than :rect (tUe draws each from its path).
  (let [{:keys [x y width height] :as r} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :white)
        [fill-tok fill] (color-of theme :fill-outline color)
        [stroke-tok stroke] (color-of theme :stroke-outline color)
        text-col (color-of theme :text color)
        laid-out (lay-out object shape-font-size (- width (* 2 shape-padding)))
        lines (mapcat second laid-out)
        lh (layout/line-height shape-font-size)
        text-h (* lh (count lines))
        cx (+ x (/ width 2))
        top (- (+ y (/ height 2)) (/ text-h 2))
        d (rect-path-data r)
        widest (reduce max 0 (map :width lines))]
    (-> object
        (assoc-in [:data :path] (rect-path r))
        (assoc-in [:data :text-rect] {:x (+ x shape-padding) :y top :width (- width (* 2 shape-padding)) :height text-h})
        (as-> o (if (has-text? o)
                  (assoc-in o [:data :text-content-rect] {:x (js/Math.floor (- cx (/ widest 2))) :y top
                                                          :width (js/Math.ceil widest) :height text-h})
                  (update o :data dissoc :text-content-rect)))
        (assoc-in [:data :gfx]
                  [:g
                   [:path {:d d :data-fill fill-tok :fill fill}]
                   [:path {:d d :fill :none :stroke-linecap :round :stroke-linejoin :round :stroke-width 2
                           :data-stroke stroke-tok :stroke stroke}]
                   (text-gfx laid-out top shape-font-size (fn [{:keys [width]}] (- cx (/ width 2))) text-col)]))))

;; ---------------------------------------------------------------------------
;; Text

(def ^:private text-font-size 18)

(defmethod render-object :text [object {:keys [theme]}]
  ;; TODO(port): fixed-width text boxes (wrapping), alignment, font sizes.
  (let [{:keys [x y]} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :default)
        text-col (color-of theme :text-col color)
        laid-out (lay-out object text-font-size nil)
        lines (mapcat second laid-out)
        r {:x x :y y :width (layout/text-width lines) :height (* (layout/line-height text-font-size) (count lines))}]
    (-> object
        (assoc-in [:data :rect] r)
        (assoc-in [:data :text-rect] r)
        (assoc-in [:data :gfx] (text-gfx laid-out y text-font-size (constantly x) text-col)))))

(defn text-of [object] (str/join "\n" (map (comp layout/block-text val) (blocks object))))

;; ---------------------------------------------------------------------------
;; Sections

(defmethod render-object :frame [object {:keys [theme]}]
  ;; TODO(port): the label text (frames' :content), other frame types.
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :light-gray)
        [border-tok border] (color-of theme :frame-border color)
        [label-tok label] (color-of theme :bg :silver)
        text (some (comp not-empty layout/block-text val) (get-in object [:data :content]))]
    (update object :data merge
            {:gfx [:rect.border {:x x :y y :width width :height height :rx 3 :fill :none :stroke-width 2
                                 :data-stroke border-tok :stroke border}]
             :overlay-gfx [:g
                           [:g.content
                            [:g [:g [:g [:g nil nil
                                         [:text {:hover-props {} :data-fill label-tok :fill label}
                                          [:tspan {:x x :y (+ y 12.5) :font-family layout/font-family :font-size 13
                                                   :font-style :normal :font-weight :normal}
                                           (or text "")]]]]]]]
                           nil]
             :text-anchor {:x x :y (- y 16)}
             :text-rect {:x x :y (- y 16) :width 16 :height 16}})))

;; ---------------------------------------------------------------------------
;; Mind maps

(def ^:private mindmap-padding {:x 20 :y 18})

(defmethod render-object :mindmap [object {:keys [theme]}]
  ;; TODO(port): child nodes, their lines and layouts; node colors and styles.
  (let [{:keys [x y]} (get-in object [:data :rect])
        font-size 27
        lh (layout/line-height font-size)
        laid-out (lay-out object font-size nil)
        lines (mapcat second laid-out)
        tw (layout/text-width lines)
        th (* lh (max 1 (count lines)))
        {px :x py :y} mindmap-padding
        w (+ tw (* 2 px))
        h (+ th (* 2 py))
        r {:x x :y y :width w :height h}
        [bg-tok bg] (color-of theme :bg :white)
        text-col (color-of theme :text :white)
        local {:x px :y py :width tw :height th}]
    (-> object
        (update-in [:data :content]
                   (fn [content]
                     (reduce (fn [content [id _]] (update content id assoc :rect local :text-rect local))
                             content (filter (comp seq second) laid-out))))
        (update :data merge
                {:rect r
                 :container-rect r
                 :text-rect {:x (+ x px) :y (+ y py) :width tw :height th}
                 :rgfx [:g nil
                        [:rect {:x 0 :y 0 :width w :height h :rx 6 :ry 6 :data-fill bg-tok :fill bg}]
                        nil nil
                        (text-gfx laid-out py font-size (constantly px) text-col)]}))))
