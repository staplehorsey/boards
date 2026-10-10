(ns board.canvas.draw
  "How each object type draws onto the canvas: by default its stored :gfx
  hiccup (red.canvas.draw) with per-type tag functions. Original:
  board.canvas.draw (main.js:477600-477720, 279741-279801)."
  (:require [account.avatar.state]
            [board.editor.canvas :as editor-canvas]
            [board.frame.model :as frame]
            [board.mindmap.canvas :as mindmap-canvas]
            [board.mindmap.gfx :as mindmap-gfx]
            [board.voting.gfx :as vote-gfx]
            [board.mindmap.state.move]
            [board.object.model :as object-model]
            [board.object.render :as render]
            [board.connector.state.navigate]
            [board.link.item]
            [theme.model.token]
            [common.reactions.state]
            [clojure.walk :as walk]
            [geom.rect :as rect]
            [icon.state :as icon]
            [red.canvas.draw :as draw]
            [uni.flow :as flow :refer [<sub]]))

(def object-type object-model/object-type)
(defn gfx [object] (get-in object [:data :gfx]))

(defn dom-gfx
  "An object's drawing as SVG hiccup for the DOM (a placeholder shown in an
  overlay): without the :hover-props only the canvas painter reads, which a
  DOM element would take as an unknown attribute."
  [object]
  (walk/postwalk #(if (map? %) (dissoc % :hover-props) %) (gfx object)))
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

(defn- outset* [{:keys [x y width height]} dx dy]
  {:x (- x dx) :y (- y dy) :width (+ width (* 2 dx)) :height (+ height (* 2 dy))})
(defn- outset [r d] (outset* r d d))

(defmulti draw-rect
  "The rect a sprite covers: the object rect with room for strokes and shadows."
  object-type)
(defmethod draw-rect :default [object]
  (some-> (object-model/full-rect object) (outset 10)))
;; Original: the :connector draw-rect, room for its label (wider when filled).
(defmethod draw-rect :connector [object]
  (let [r (object-rect object)
        t (get-in object [:data :text-rect])]
    (some-> (if (and r (rect/rect? t) (pos? (:width t)))
              (rect/bounding-rect [r (if (= :fill (get-in object [:data :style :deco]))
                                       (outset* t (/ (:height t) 2) 0)
                                       t)])
              r)
            (outset 10))))
;; A mind map node draws its :rgfx relative to its rect (the sprite is moved
;; there, see board.canvas.facets.objects), with its branch line reaching
;; back to the parent (:connector-rect, also relative).
(defmethod draw-rect :mindmap [object]
  (when-let [{:keys [width height]} (object-rect object)]
    (let [r {:x 0 :y 0 :width width :height height}
          c (get-in object [:data :connector-rect])]
      (outset (if (rect/rect? c) (rect/bounding-rect [r c]) r) 10))))
(defmethod draw-rect :text [object]
  (some-> (object-rect object) (outset 20)))

(defmethod draw-rect :mindmap [object]
  ;; Room for the branch line to the parent, and the collapse button or the
  ;; collapsed count badge. Rects of nodes drawn from :rgfx are relative.
  (when-let [r (object-rect object)]
    (let [relative? (some? (rgfx object))
          base (if relative? (assoc r :x 0 :y 0) r)
          extra (if (mindmap-gfx/style object :collapsed?)
                  (mindmap-gfx/collapsed-badge-rect object relative?)
                  (let [{:keys [cx cy]} (mindmap-gfx/collapse-button object relative?)]
                    {:x (- cx 10) :y (- cy 10) :width 20 :height 20}))
          conn (get-in object [:data :connector-rect])]
      (outset (rect/bounding-rect [base conn extra]) 10))))

(defmulti draw-object?
  "Whether there is anything to draw."
  object-type)
(defmethod draw-object? :default [object] (or (some? (gfx object)) (some? (rgfx object)) (some? (overlay-gfx object))))
(defmethod draw-object? :mindmap [object] (some? (or (gfx object) (rgfx object))))

(defmulti support-object-overlay?
  "Whether objects of this type can have an overlay sprite (\"<id>-o\"),
  drawn right after the object itself. Original: PXh."
  object-type)
(defmethod support-object-overlay? :default [_] false)
(defmethod support-object-overlay? :mindmap [_] true)
(defmethod support-object-overlay? :frame [_] true)

(defmulti draw-object-overlay?
  "Whether the object draws an overlay sprite above it (and below its
  children). Original: draw-object-overlay? (WXh)."
  (fn [object _deps] (object-type object)))
(defmethod draw-object-overlay? :default [object _] (some? (overlay-gfx object)))
(defmethod draw-object-overlay? :mindmap [object _]
  ;; A node that isn't a root and isn't collapsed (Gnf): its collapse button.
  (or (some? (overlay-gfx object))
      (not (or (get-in object [:data :is-root?]) (nil? (parent-object-id object))
               (get-in object [:data :style :collapsed?]) (get-in object [:data :inherited-style :collapsed?])))))

(defn- frame-overlay
  "A device frame's overlay: its status bar and keyboard images and its
  border (the label is drawn by the label layer). Original: cAh."
  [object]
  (let [[_ & kids] (overlay-gfx object)
        images (seq (filter #(and (vector? %) (= :image (first %))) kids))
        border (last kids)]
    (when (or images border)
      {:features images :border border})))

(defmethod draw-object-overlay? :frame [object _] (some? (frame-overlay object)))

(defmulti cursor
  "The cursor over `object` at board point `pos`, or nil for the default
  one. Original: board.canvas.draw/cursor (j$g).
  A note's (qK) is in board.plan.note.canvas, a stack's buttons' (YAh) in
  board.plan.stack.canvas, a link's open button's (zAh) in board.link.canvas
  and a video attachment's play button's (g8b) in board.attachment.canvas."
  (fn [_vk object _pos] (object-type object)))
(defmethod cursor :default [vk object pos]
  (when (supports-rtf? object) (editor-canvas/object-cursor vk object pos)))
;; Original: the :mindmap j$g, with K_g.
(defmethod cursor :mindmap [vk object pos]
  (if (mindmap-canvas/on-button? @flow/app-db object pos)
    :pointer
    (editor-canvas/object-cursor vk object pos)))

;; Original: the :connector j$g, with qnh.
(defmethod cursor :connector [vk object pos]
  (if (flow/sub @flow/app-db :board.connector.state.navigate/navigate-on-click? vk)
    :pointer
    (editor-canvas/object-cursor vk object pos)))

(defmulti object-deps
  "Extra render inputs of an object (reactive)."
  (fn [_vk object & _] (object-type object)))
(defmethod object-deps :default [vk object & _]
  (when (supports-rtf? object)
    ;; The text element under the pointer (cPf), drawn with its :hover-props.
    {:hover-id (<sub :board.editor.canvas/object-hover-id vk (:item-id object))}))
(defmethod object-deps :mindmap [vk object & _]
  {:hover-id (<sub :board.editor.canvas/object-hover-id vk (:item-id object))
   :show-collapse-button? (<sub :board.mindmap.canvas/show-collapse-button? vk object)
   :fade? (<sub :board.mindmap.state.move/fade? (:item-id object))})

(defn- svg-icon
  "An <svg> referring to an icon from the icon library: the icon's own hiccup
  scaled from its partition's size, with its #444 drawn in the icon color.
  An icon that isn't loaded yet calls :on-load once its partition arrives.
  Original: fQf."
  [defs ^js ctx tag {:keys [data-icon-name data-icon-partition data-icon-color data-fill color-mapping on-load width]
                     :as attrs} children]
  (if data-icon-name
    (if-let [g (flow/sub @flow/app-db :icon.state/icon-svg data-icon-partition data-icon-name)]
      (let [size (some-> data-icon-partition (subs 1) js/parseInt)
            s (/ (draw/num width) size)
            c (some-> (or data-fill data-icon-color) (as-> c (or (when color-mapping (color-mapping c)) c)))]
        (.save ctx)
        (.scale ctx s s)
        (draw/draw! ctx g :color-mapping (when c {"#444" c "#444444" c}))
        (.restore ctx)
        defs)
      (do (icon/wait-for-icon! data-icon-partition data-icon-name on-load)
          defs))
    (draw/draw-svg' defs ctx tag attrs children)))

(defn- ref-icon-names
  "The icons to try for the item a mention names (the item's own, then one of the library's
  that stands for its kind), and the color it takes: the alert icon for an item that isn't
  there. Original: RPf (the item's icon by its type, with the locked and missing variants)."
  [item-id]
  (if-let [item (flow/sub @flow/app-db (keyword "items.state" "item") item-id)]
    (let [{:keys [icon-name color]} (board.link.item/link-data item)
          kind (cond (= :folder (:item-type item)) "folder"
                     (= :multipage (:item-type item)) "folders"
                     (= :board (get-in item [:data :file-type])) "layout-dashboard"
                     :else "file-text")]
      [[icon-name kind] (or color :default)])
    [["circle-alert"] :default]))

(defn- ref-icon-tag
  "The icon of a mention: drawn from the icon library (once it has loaded) at its place."
  [on-load]
  (fn [defs ^js ctx _tag {:keys [item-id x y size color-name]} _children]
    (let [[names color] (ref-icon-names item-id)
          [icon-name match] (some (fn [n] (when-let [m (and n (render/match-icon n size :fill))] [n m])) names)]
      (when match
        (let [{:keys [partition icon-type]} match
              css (when (#{"g" "o"} icon-type)
                    (theme.model.token/token->csscol :text-col (or (keyword color) :default) nil :light))]
          (.save ctx)
          (.translate ctx (draw/num x) (draw/num y))
          (svg-icon defs ctx :svg {:data-icon-name icon-name :data-icon-partition partition :data-icon-color css
                                   :width size :on-load on-load} nil)
          (.restore ctx)))
      defs)))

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

(defn- user-avatar
  "A user's avatar. The reference draws the service's (\"Local user\"), not the
  workspace member's, on the canvas as in thumbnails."
  [user-id _thumbnail?]
  (flow/sub @flow/app-db :account.avatar.state/service-avatar user-id))

(defn- avatar-tag
  "An author avatar: its image clipped to a circle. Original: VMf."
  [on-load thumbnail?]
  (fn [defs ^js ctx _tag {:keys [user-id x y width height]} _children]
    (when-let [avatar (user-avatar user-id thumbnail?)]
      (let [r (/ (min width height) 2)]
        (.save ctx)
        (.beginPath ctx)
        (.arc ctx (+ x (/ width 2)) (+ y (/ height 2)) r 0 (* 2 js/Math.PI))
        (.clip ctx)
        (draw/draw! ctx (avatar-gfx avatar {:x x :y y :width width :height height} nil) :on-load on-load)
        (.restore ctx)
        defs))))

;; A native emoji, drawn with the system's emoji font on a canvas and trimmed to
;; its pixels, centered in a square. Original: PFg (as a blob URL).
(def ^:private emoji-canvas
  (memoize
   (fn [emoji]
     (try
       (let [size 512
             c (js/document.createElement "canvas")
             _ (set! (.-width c) size)
             _ (set! (.-height c) size)
             ^js g (.getContext c "2d")]
         (set! (.-font g) "256px 'Apple Color Emoji', 'Segoe UI Emoji', 'Segoe UI Symbol', 'Noto Color Emoji'")
         (set! (.-textBaseline g) "middle")
         (set! (.-textAlign g) "center")
         (.fillText g emoji 256 256)
         (let [data (.-data (.getImageData g 0 0 size size))
               [x0 y0 x1 y1] (loop [i 3 x0 size y0 size x1 0 y1 0]
                               (if (< i (.-length data))
                                 (if (pos? (aget data i))
                                   (let [p (quot i 4) x (rem p size) y (quot p size)]
                                     (recur (+ i 4) (min x0 x) (min y0 y) (max x1 x) (max y1 y)))
                                   (recur (+ i 4) x0 y0 x1 y1))
                                 [x0 y0 x1 y1]))
               w (inc (- x1 x0)) h (inc (- y1 y0))]
           (when (and (pos? w) (pos? h))
             (let [n (max w h)
                   t (js/document.createElement "canvas")
                   _ (set! (.-width t) n)
                   _ (set! (.-height t) n)]
               (.drawImage (.getContext t "2d") c x0 y0 w h (/ (- n w) 2) (/ (- n h) 2) w h)
               t))))
       (catch :default _ nil)))))

(defn- emoji-tag
  "An emoji: a native one as an image of the system's emoji font, a custom
  one (an id of the workspace's, `emoji-id-<uuid>`) as its picture, drawn
  once it has loaded. Original: yPf."
  [on-load]
  (fn [defs ^js ctx _tag {:keys [emoji-id x y width height]} _children]
    (when (string? emoji-id)
      (if (.startsWith emoji-id "emoji-id-")
        (when-let [url (flow/sub @flow/app-db :common.reactions.state/custom-emoji-url emoji-id)]
          (draw/draw! ctx [:image {:x x :y y :width width :height height :xlink-href url
                                   :preserve-aspect-ratio "xMidYMid meet"}]
                      :on-load on-load))
        (when-let [c (emoji-canvas emoji-id)]
          (.drawImage ctx c (draw/num x) (draw/num y) (draw/num width) (draw/num height)))))
    defs))

(defn default-tag-fns [object {:keys [draw-editor-canvas-content? thumbnail?]} on-load]
  (let [fns (if draw-editor-canvas-content? editor-tag-fns static-tag-fns)]
    (if (supports-rtf? object)
      (assoc fns
             :emoji (emoji-tag on-load)
             :ref-icon (ref-icon-tag on-load)
             :g.content (content-tag draw-editor-canvas-content?)
             :avatar (avatar-tag on-load thumbnail?))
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
  [^js ctx object {:keys [x y user-id avatar-padding avatar-size color-mapping] :as attrs} gradient-token thumbnail?]
  (when-let [label (some-> (user-avatar user-id thumbnail?) display-name)]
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
                          (draw-author-name! ctx object attrs token (:thumbnail? deps))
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

;; A node dragged, or under the dragged one, stays where it was, faded.
;; Original: U_g (fRc .3).
(defmethod draw-object :mindmap [ctx object rect deps flags scale on-load]
  (when (:fade? deps) (set! (.-globalAlpha ^js ctx) 0.3))
  ((get-method draw-object :default) ctx object rect deps flags scale on-load))

(defmulti draw-object-overlay
  "Draws an object's overlay into `ctx`. Original: draw-object-overlay (iRf)."
  (fn [_ctx object & _] (object-type object)))

(defmethod draw-object-overlay :default [ctx object rect deps flags scale on-load]
  (when-let [g (overlay-gfx object)]
    (prepare! ctx rect)
    (draw/draw! ctx g :on-load on-load :tag-fns (object-tag-fns object deps flags scale on-load)
                :color-mapping (:color-mapping flags))
    ctx))

(defn- rounded-rect!
  "A rounded rect path, corners as paper.js draws them."
  [^js ctx {:keys [x y width height]} r]
  (let [k (* r 0.5522847498)
        right (+ x width) bottom (+ y height)]
    (doto ctx
      (.beginPath)
      (.moveTo (+ x r) y)
      (.lineTo (- right r) y)
      (.bezierCurveTo (+ (- right r) k) y right (- (+ y r) k) right (+ y r))
      (.lineTo right (- bottom r))
      (.bezierCurveTo right (+ (- bottom r) k) (+ (- right r) k) bottom (- right r) bottom)
      (.lineTo (+ x r) bottom)
      (.bezierCurveTo (- (+ x r) k) bottom x (+ (- bottom r) k) x (- bottom r))
      (.lineTo x (+ y r))
      (.bezierCurveTo x (- (+ y r) k) (- (+ x r) k) y (+ x r) y)
      (.closePath))))

;; A device frame: the images clipped to the screen (an iPhone 14's rounded
;; one), then the device. Original: the :frame iRf with children-clip-path
;; (kch).
(defmethod draw-object-overlay :frame [ctx object rect _deps flags _scale on-load]
  (when-let [{:keys [features border]} (frame-overlay object)]
    (prepare! ctx rect)
    (when features
      (let [clip (when (= :iphone-14 (get-in object [:data :frame-type]))
                   (let [r (frame/iphone-14-screen-radius)
                         {:keys [x y width height]} (frame/content-rect object)]
                     {:x (- x 2) :y (- y 2) :width (+ width 4) :height (+ height 4) :r r}))]
        (when clip
          (.save ctx)
          (rounded-rect! ctx clip (min (:r clip) (:width clip) (:height clip)))
          (.clip ctx))
        (draw/draw! ctx (into [:g] features) :on-load on-load :color-mapping (:color-mapping flags))
        (when clip (.restore ctx))))
    (when border
      (draw/draw! ctx border :on-load on-load :color-mapping (:color-mapping flags)))
    ctx))

(defmethod draw-object :simple-note [ctx object rect deps flags scale on-load]
  (when-let [g (gfx object)]
    (prepare! ctx rect)
    (draw-shadows! ctx object scale)
    (draw/draw! ctx g
                :hover-id (:hover-id deps)
                :tag-fns (object-tag-fns object deps flags scale on-load)
                :color-mapping (:color-mapping flags))
    (vote-gfx/draw-bubble! ctx object (:vote-bubble deps) (:color-mapping flags))
    ctx))

;; The collapse button: a white circle ringed in the branch color, as wide
;; as the branch line (4). Original: the :mindmap iRf with rnf and qnf.
;; The overlay fades to .6 while the node's subtree is dragged (fRc in iRf).
(defmethod draw-object-overlay :mindmap [ctx object rect deps flags scale on-load]
  (when (:fade? deps) (set! (.-globalAlpha ^js ctx) 0.6))
  (prepare! ctx rect)
  (draw-shadows! ctx object scale)
  (when-let [g (overlay-gfx object)]
    (draw/draw! ctx g
                :on-load on-load
                :tag-fns (object-tag-fns object deps flags scale on-load)
                :color-mapping (:color-mapping flags)))
  (when (:show-collapse-button? deps)
    (let [{:keys [cx cy r]} (mindmap-gfx/collapse-button object (some? (rgfx object)))
          w 4
          stroke (str "bg/" (name (or (mindmap-gfx/style object :color) :default)))]
      (draw/draw! ctx [:circle {:cx cx :cy cy :r (- r (/ w 2)) :fill "bg/white" :data-fill "bg/white"
                                :stroke stroke :data-stroke stroke :stroke-width w}]
                  :color-mapping (:color-mapping flags))))
  ctx)

;; ---------------------------------------------------------------------------
;; Movement overlays: what a moving object draws above the board.
;; Original: UOf, drawn by the movement overlays WOf.

(defmulti movement-overlay-rect
  "The rect (in the board) a movement overlay covers."
  (fn [overlay] (object-type (:object overlay))))

(defmulti draw-movement-overlay
  "Draws a movement overlay (see board.object.state.moving/movement-overlay)
  into `ctx`, a sprite covering `rect`."
  (fn [_ctx overlay _rect _flags] (object-type (:object overlay))))

(defn- movement-shadow!
  "A drop shadow under a path, as the original's shadow styles g1g, f1g and
  h1g draw it: offset down by `y`, blurred by `blur`, black at `opacity`."
  [ctx path {:keys [y blur opacity]}]
  (draw-shadow! ctx (assoc path :x 0 :y y :blur blur :fill-color "shadow-fill/white"
                           :color (str "rgba(0, 0, 0, " opacity ")"))
                1))

(defn- circle-d [cx cy r]
  (str "M" (- cx r) " " cy "a" r " " r " 0 1 0 " (* 2 r) " 0a" r " " r " 0 1 0 " (* -2 r) " 0z"))

(def ^:private badge-color "oklch(47% 0.032202 248)")

(defn- card!
  "A white card with a drop shadow. Original: xnf."
  [ctx rect radius shadow color-mapping]
  (movement-shadow! ctx {:path2d (rounded-rect-path ctx rect radius)} shadow)
  (draw/draw! ctx [:rect (assoc rect :rx radius :ry radius :fill "bg/white" :data-fill "bg/white")]
              :color-mapping color-mapping))

(defmethod movement-overlay-rect :mindmap [{:keys [object node-count line-rect]}]
  (let [{:keys [x y width height]} (object-rect object)
        r (rect/bounding-rect [{:x 0 :y 0 :width width :height height}
                               line-rect
                               (when (> node-count 1) {:x (- width 10) :y -10 :width 20 :height 20})])
        {rx :x ry :y rw :width rh :height} (outset r 10)]
    {:x (+ x rx) :y (+ y ry) :width rw :height rh}))

;; Original: i1g. The node's own coordinates start at its rect.
(defmethod draw-movement-overlay :mindmap [^js ctx {:keys [object node-count line]} rect {:keys [color-mapping]}]
  (let [{:keys [x y width height]} (object-rect object)
        radius (if (zero? (get-in object [:data :level] 0)) 6 3)
        card {:x 0 :y 0 :width width :height height}
        multiple? (> node-count 1)
        draw! (fn [form] (draw/draw! ctx form :color-mapping color-mapping))]
    (prepare! ctx rect)
    (.translate ctx x y)
    (when line
      (.save ctx)
      (set! (.-globalAlpha ctx) 0.3)
      (draw! line)
      (.restore ctx))
    (when multiple?
      (card! ctx (-> card (update :x + 4) (update :y + 4) (update :width - 8)) radius {:y 6 :blur 10 :opacity 0.1} color-mapping))
    (card! ctx card radius {:y 2 :blur 2 :opacity 0.08} color-mapping)
    (when-let [content (nth (rgfx object) 5 nil)] (draw! content))
    (when multiple?
      (let [cx width cy 0]
        (movement-shadow! ctx {:d (circle-d cx cy 10)} {:y 2 :blur 4 :opacity 0.12})
        (draw! [:circle {:cx cx :cy cy :r 10 :fill badge-color}])
        (draw! [:text {:x cx :y (+ cy 4) :fill "#FFFFFF" :font-family "Dinsical, system-ui, sans-serif"
                       :font-size 13 :font-weight 500 :text-anchor :middle}
                [:tspan (str node-count)]])))
    ctx))
