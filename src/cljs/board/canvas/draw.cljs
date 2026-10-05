(ns board.canvas.draw
  "How each object type draws onto the canvas: by default its stored :gfx
  hiccup (red.canvas.draw) with per-type tag functions. Original:
  board.canvas.draw (main.js:477600-477720, 279741-279801)."
  (:require [account.avatar.state]
            [board.editor.canvas]
            [board.frame.model :as frame]
            [board.object.model :as object-model]
            [geom.rect :as rect]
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

(defmulti draw-object?
  "Whether there is anything to draw."
  object-type)
(defmethod draw-object? :default [object] (or (some? (gfx object)) (some? (rgfx object)) (some? (overlay-gfx object))))

(defmulti draw-object-overlay?
  "Whether the object draws an overlay sprite above it (and below its
  children). Original: draw-object-overlay? (WXh)."
  (fn [object _deps] (object-type object)))
(defmethod draw-object-overlay? :default [object _] (some? (overlay-gfx object)))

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

(defmulti object-deps
  "Extra render inputs of an object (reactive)."
  (fn [_vk object & _] (object-type object)))
(defmethod object-deps :default [vk object & _]
  (when (supports-rtf? object)
    ;; The text element the pointer is over draws hovered.
    {:hover-id (flow/<sub :board.editor.canvas/object-hover-id vk (:item-id object))}))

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

(defn- avatar-tag
  "An author avatar: its image clipped to a circle. Original: VMf.
  TODO(port): drawing the avatar image (FMf); this only requests it."
  [defs _ctx _tag attrs _children]
  (flow/sub @flow/app-db :account.avatar.state/user-avatar (:user-id attrs))
  defs)

(defn default-tag-fns [object {:keys [draw-editor-canvas-content?]} _on-load]
  (let [fns (if draw-editor-canvas-content? editor-tag-fns static-tag-fns)]
    (if (supports-rtf? object)
      ;; TODO(port): :ref-icon (RPf), :emoji (yPf).
      (assoc fns
             :g.content (content-tag draw-editor-canvas-content?)
             :avatar avatar-tag)
      fns)))

(defmulti object-tag-fns (fn [object & _] (object-type object)))
(defmethod object-tag-fns :default [object deps _flags _scale on-load] (default-tag-fns object deps on-load))

;; TODO(port): author names under stickies (yhi → whi).
(defmethod object-tag-fns :simple-note [object deps _flags _scale on-load]
  (assoc (default-tag-fns object deps on-load) :author-name (fn [defs _ _ _ _] defs)))

(defn- prepare! [^js ctx rect]
  ;; Sprites are drawn in rect-local coordinates. (The original also resizes
  ;; standalone canvases here unless :skip-canvas-resize?.)
  (.translate ctx (- (:x rect)) (- (:y rect))))

;; TODO(port): per-type shadows (board.object.gfx/shadow, cQf/aQf).
(defn- draw-shadows! [_ctx _object _scale] nil)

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
    ;; TODO(port): vote bubbles (l1g).
    ctx))

