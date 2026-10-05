(ns board.canvas.draw
  "How each object type draws onto the canvas: by default its stored :gfx
  hiccup (red.canvas.draw) with per-type tag functions. Original:
  board.canvas.draw (main.js:477600-477720, 279741-279801)."
  (:require [account.avatar.state]
            [board.object.render :as render]
            [red.canvas.draw :as draw]
            [uni.flow :as flow]))

(defn object-type [object] (get-in object [:data :object-type]))
(defn gfx [object] (get-in object [:data :gfx]))
(defn rgfx [object] (get-in object [:data :rgfx]))
(defn overlay-gfx [object] (get-in object [:data :overlay-gfx]))
(defn object-rect [object] (get-in object [:data :rect]))
(defn order [object] (get-in object [:data :order]))
(defn parent-object-id [object] (get-in object [:data :parent-object-id]))
(defn deleted? [object] (some? (get object :deleted)))

(defmulti supports-rtf?
  "Whether the object has rich text content (drawn from :g.content).
  Original: board.text.model/supports-rtf?."
  object-type)
(defmethod supports-rtf? :default [_] false)
(doseq [t [:simple-note :shape :text :link :icon :mindmap :fresh-table :stack :code :w-annotation :w-icon
           :w-tabs :w-group :w-slider :w-tooltip :sd-actor :sequence-diagram :w-input :w-dropdown :w-button]]
  (defmethod supports-rtf? t [_] true))

(defn- outset [{:keys [x y width height]} d]
  {:x (- x d) :y (- y d) :width (+ width (* 2 d)) :height (+ height (* 2 d))})

(defmulti draw-rect
  "The rect a sprite covers: the object rect with room for strokes and shadows."
  object-type)
(defmethod draw-rect :default [object]
  ;; TODO(port): full-rect (board.object.model) grows the rect for rotation/decorations.
  (some-> (object-rect object) (outset 10)))
(defmethod draw-rect :text [object]
  (some-> (object-rect object) (outset 20)))

(defmulti draw-object?
  "Whether there is anything to draw."
  object-type)
(defmethod draw-object? :default [object] (or (some? (gfx object)) (some? (overlay-gfx object))))

(defmulti draw-object-overlay? (fn [object _deps] (object-type object)))
(defmethod draw-object-overlay? :default [object _] (some? (overlay-gfx object)))

(defmulti object-deps
  "Extra render inputs of an object (reactive)."
  (fn [_vk object & _] (object-type object)))
(defmethod object-deps :default [_vk object & _]
  (when (supports-rtf? object)
    ;; TODO(port): the hovered text block (cPf).
    {:hover-id nil}))

(defn- svg-icon
  "An <svg> referring to an icon from the icon library."
  [defs ctx tag attrs children]
  (if (:data-icon-name attrs)
    ;; TODO(port): icon library lookup (:icons.state/icon-gfx) and drawing.
    defs
    (draw/draw-svg' defs ctx tag attrs children)))

(def ^:private editor-tag-fns {:svg svg-icon})

(def ^:private static-tag-fns
  ;; Text is drawn by the DOM editor unless marked always visible.
  (assoc editor-tag-fns :text (fn [defs ctx tag attrs children]
                                (when (= "always-visible" (:class attrs))
                                  (draw/draw-svg' defs ctx tag attrs children)))))

(defn- content-tag [draw-content?]
  (fn [defs ctx _tag attrs children]
    (when draw-content? (draw/draw-children defs ctx attrs children))))

(defn avatar-gfx
  "An avatar as hiccup: a colored circle with the initials, covered by the
  photo when there is one. Under automation the color is fixed. Original: FMf."
  [{:keys [photo-url initials color]} rect clip-id]
  (let [color (if (.-webdriver js/navigator) "oklch(63% 0.232857 322)" color)
        {:keys [x y width height] :as rect} (select-keys rect [:x :y :width :height])
        circle {:cx (+ x (/ width 2)) :cy (+ y (/ height 2)) :r (/ (min width height) 2)}
        r (max (* height 0.4) 6)]
    (when (or color photo-url)
      [:g
       (when clip-id [:clipPath {:id clip-id} [:circle circle]])
       [:circle (assoc circle :fill color)]
       [:text {:font-size r :font-weight "500" :font-family "Dinsical, system-ui, sans-serif" :fill "#FFFFFF"
               :text-anchor :middle}
        [:tspan {:x (:cx circle) :y (+ (:cy circle) (/ r 3))} initials]]
       (when photo-url
         [:image (assoc rect :preserve-aspect-ratio "xMidYMid slice" :xlink-href photo-url
                        :clip-path (when clip-id (str "url(#" clip-id ")")))])])))

(defn- avatar-tag
  "An author avatar: its image clipped to a circle. Original: VMf."
  [on-load]
  (fn [defs ^js ctx _tag {:keys [user-id x y width height]} _children]
    (when-let [avatar (flow/sub @flow/app-db :account.avatar.state/user-avatar user-id)]
      (let [r (/ (min width height) 2)]
        (.save ctx)
        (.beginPath ctx)
        (.arc ctx (+ x (/ width 2)) (+ y (/ height 2)) r 0 (* 2 js/Math.PI))
        (.clip ctx)
        (draw/draw! ctx (avatar-gfx avatar {:x x :y y :width width :height height} nil) :on-load on-load)
        (.restore ctx)
        defs))))

(defn default-tag-fns [object {:keys [draw-editor-canvas-content?]} on-load]
  (let [fns (if draw-editor-canvas-content? editor-tag-fns static-tag-fns)]
    (if (supports-rtf? object)
      ;; TODO(port): :ref-icon (RPf), :emoji (yPf).
      (assoc fns
             :g.content (content-tag draw-editor-canvas-content?)
             :avatar (avatar-tag on-load))
      fns)))

(defmulti object-tag-fns (fn [object & _] (object-type object)))
(defmethod object-tag-fns :default [object deps _flags _scale on-load] (default-tag-fns object deps on-load))

;; The baseline offset of a line of text without a line height: the original
;; centers the font's content box (ascent + descent, as the browser lays out a
;; span) on the line. Original: rQc with hOc/mQc.
(defonce ^:private metrics-ctx (delay (.getContext (js/document.createElement "canvas") "2d")))
(def ^:private baseline-offset
  (memoize (fn [font]
             (let [^js c @metrics-ctx
                   _ (set! (.-font c) font)
                   m (.measureText c "|MÉq")
                   a (.-fontBoundingBoxAscent m)
                   d (.-fontBoundingBoxDescent m)]
               (- (js/Math.floor (/ (+ a d) 2)) d)))))

(def ^:private author-font "normal 500 12px Dinsical, system-ui, sans-serif")

(defn- display-name
  "The name shown for a user: name, email or initials. Original: IG."
  [{:keys [name email initials]}]
  (some #(when-not (or (nil? %) (= "" %)) %) [name email initials]))

(defn- draw-author-name!
  "The author's name next to the avatar, clipped to the object and faded out
  towards its right edge. Original: whi."
  [^js ctx object {:keys [x y user-id avatar-padding avatar-size color-mapping] :as attrs} gradient-token]
  (when-let [label (some-> (flow/sub @flow/app-db :account.avatar.state/user-avatar user-id) display-name)]
    (let [{rx :x ry :y rw :width rh :height} (object-rect object)
          right (+ rx rw)
          color (fn [token] (or (when color-mapping (color-mapping token)) token))
          fade {:x (- right avatar-padding) :y (- y avatar-padding) :width avatar-padding :height avatar-size}
          gradient (.createLinearGradient ctx (:x fade) 0 (+ (:x fade) (:width fade)) 0)]
      (.save ctx)
      (.beginPath ctx)
      (.rect ctx rx ry rw rh)
      (.clip ctx)
      (set! (.-font ctx) author-font)
      (draw/set-fill! ctx (select-keys attrs [:fill :data-fill :color-mapping]))
      (set! (.-textAlign ctx) "left")
      (.fillText ctx label x (+ y (baseline-offset author-font)))
      (.addColorStop gradient 0 (color (str gradient-token "/0")))
      (.addColorStop gradient (/ (- right 5 (:x fade)) (:width fade)) (color gradient-token))
      (.beginPath ctx)
      (.rect ctx (:x fade) (:y fade) (:width fade) (:height fade))
      (set! (.-fillStyle ctx) gradient)
      (.fill ctx)
      (.restore ctx))))

(defmethod object-tag-fns :simple-note [object deps _flags _scale on-load]
  (let [token (str "sticky-fill/" (name (get-in object [:data :style :color] :dark-purple)))]
    (assoc (default-tag-fns object deps on-load)
           :author-name (fn [defs ctx _ attrs _]
                          (draw-author-name! ctx object attrs token)
                          defs))))

(defn- prepare! [^js ctx rect]
  ;; Sprites are drawn in rect-local coordinates. (The original also resizes
  ;; standalone canvases here unless :skip-canvas-resize?.)
  (.translate ctx (- (:x rect)) (- (:y rect))))

;; ---------------------------------------------------------------------------
;; Shadows

(def ^:private shadow-styles
  "Original: vDc."
  {"white-fill-shadow" {:x 0 :y 2 :blur 6 :opacity 0.03}
   "light-gray-fill-shadow" {:x 0 :y 2 :blur 6 :opacity 0.09}
   "yellow-fill-shadow" {:x 0 :y 2 :blur 6 :opacity 0.12}
   "fill-shadow" {:x 0 :y 2 :blur 6 :opacity 0.16}
   "frame-shadow" {:x 0 :y 3 :blur 8 :opacity 0.06}
   "button-shadow" {:x 0 :y 2 :blur 6 :opacity 0.03}
   "button-hover-shadow" {:x 0 :y 2 :blur 6 :opacity 0.08}
   "badge-shadow" {:x 0 :y 2 :blur 6 :opacity 0.08}})

(defn- shadow-style
  "Original: wDc."
  [id]
  (some-> (get shadow-styles id) (assoc :id id)))

(defn- fill-shadow
  "The shadow under an object filled with `color`. Original: GDc."
  [color]
  (some-> (shadow-style (get {:white "white-fill-shadow" :light-gray "light-gray-fill-shadow" :yellow "yellow-fill-shadow"}
                             color "fill-shadow"))
          (assoc :fill-color color)))

(defn- rounded-rect-path
  "A rect path with rounded corners (paper's Path.Rectangle with a radius)."
  [^js ctx rect radius]
  (let [p (if (.-createPath2D ctx) (.createPath2D ctx) (js/Path2D.))]
    (draw/rect-path! p (assoc rect :rx radius :ry radius))
    p))

(defmulti shadow
  "The shadows drawn under an object: [{:x :y :blur :fill-color :path2d|:d}].
  Original: board.object.gfx/shadow (X2)."
  (fn [_ctx object] (object-type object)))
(defmethod shadow :default [_ _] nil)

(defmethod shadow :simple-note [ctx object]
  (some-> (fill-shadow (get-in object [:data :style :color] :default))
          (assoc :path2d (rounded-rect-path ctx (object-rect object) 2))
          vector))

(defmethod shadow :shape [_ object]
  (when (= :fill (get-in object [:data :style :deco] :outline))
    (when-let [p (get-in object [:data :path])]
      (some-> (fill-shadow (get-in object [:data :style :color] :default))
              (assoc :d (render/path-d p))
              vector))))

(defmethod shadow :mindmap [ctx object]
  (when (or (get-in object [:data :is-root?]) (not (parent-object-id object)))
    (let [r (if (= 0 (get-in object [:data :level])) 6 3)
          rect (cond-> (object-rect object) (rgfx object) (assoc :x 0 :y 0))]
      (some-> (fill-shadow :white) (assoc :path2d (rounded-rect-path ctx rect r)) vector))))

(defmethod shadow :stack [ctx object]
  [(assoc (fill-shadow :white) :path2d (rounded-rect-path ctx (object-rect object) 3))])

(defn- draw-shadow!
  "Fills the shadow's path with its (mostly transparent) fill so only the
  shadow shows; shadows without a fill aren't drawn. Original: aQf."
  [^js ctx {:keys [blur x y path2d d color fill-color]} scale]
  (when fill-color
    (let [p (or path2d (if (.-createPath2D ctx) (.createPath2D ctx d) (js/Path2D. d)))]
      (.save ctx)
      (set! (.-fillStyle ctx) fill-color)
      (set! (.-shadowColor ctx) (or color "#000000"))
      (set! (.-shadowBlur ctx) (if blur (* blur scale) 0))
      (set! (.-shadowOffsetX ctx) (if x (* x scale) 0))
      (set! (.-shadowOffsetY ctx) (if y (* y scale) 0))
      (.fill ctx p)
      (.restore ctx))))

(defn- draw-shadows!
  "The object's shadows in the theme's shadow colors. Original: cQf."
  [ctx object scale]
  (doseq [s (shadow ctx object)]
    (draw-shadow! ctx (cond-> (assoc s :color "shadow/default")
                        (:fill-color s) (assoc :fill-color (str "shadow-fill/" (name (:fill-color s)))))
                  scale)))

(defmulti draw-object
  "Draws an object into `ctx` (a sprite's recording context)."
  (fn [_ctx object & _] (object-type object)))

(defmethod draw-object :default [ctx object rect deps flags scale on-load]
  (when-let [g (or (gfx object) (rgfx object))]
    (prepare! ctx rect)
    (draw-shadows! ctx object scale)
    (draw/draw! ctx g
                :hover-id (:hover-id deps)
                :on-load on-load
                :tag-fns (object-tag-fns object deps flags scale on-load)
                :color-mapping (:color-mapping flags))
    ctx))

(defmethod draw-object :simple-note [ctx object rect deps flags scale on-load]
  (when-let [g (gfx object)]
    (prepare! ctx rect)
    (draw-shadows! ctx object scale)
    (draw/draw! ctx g
                :hover-id (:hover-id deps)
                :tag-fns (object-tag-fns object deps flags scale on-load)
                :color-mapping (:color-mapping flags))
    ;; TODO(port): vote bubbles (l1g).
    ctx))

