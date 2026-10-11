(ns red.canvas.draw
  "Draws SVG-like hiccup ([:g [:rect {…}] [:text [:tspan {…} \"hi\"]]]) onto a
  2D canvas context (a real one or a Unicanvas RecordingContext).

  `draw!` threads a map of definitions (gradients and clip paths by
  \"url(#id)\") through the tree. Colors given as :data-fill / :data-stroke
  token strings go through the :color-mapping fn when there is one;
  otherwise the token string itself is the style and the renderer's color map
  resolves it. Original: red.canvas.draw (main.js:279018-279460, 477129-477372)."
  (:require [clojure.string :as str]
            [red.color :as color]))

(def ^:private two-pi (* 2 js/Math.PI))
;; Control-point offset for drawing a quarter ellipse with a cubic bezier.
(def ^:private kappa (- 1 0.551784))
(def ^:private text-align {:start "left" :middle "center" :end "right"})

(defn parse-num
  "Number or nil (\"12px\" -> 12)."
  [v]
  (when v (let [n (js/parseFloat v)] (when-not (js/Number.isNaN n) n))))

(defn num
  "Number, 0 when unparseable."
  [v]
  (let [n (js/parseFloat v)] (if (js/Number.isNaN n) 0 n)))

(defn parse-numbers
  "\"1,2 -3.5.5\" -> [1 2 -3.5 0.5] (SVG number lists)."
  [s]
  (loop [i 0 token "" dot? false out []]
    (if (< i (count s))
      (let [ch (nth s i)
            flush (fn [out] (if (= "" token) out (conj out (num token))))]
        (cond
          (or (= "," ch) (= " " ch)) (recur (inc i) "" false (flush out))
          (= "-" ch) (recur (inc i) ch false (flush out))
          (= "." ch) (if dot?
                       (recur (inc i) ch true (conj out (num token)))
                       (recur (inc i) (str token ch) true out))
          :else (recur (inc i) (str token ch) dot? out)))
      (if (= "" token) out (conj out (num token))))))

(defn- with-opacity [c opacity] (if (< opacity 1) (color/with-alpha c opacity) c))

(defn- map-color [c mapping]
  (if mapping (or (mapping c) c) c))

(defn- token-with-alpha [token alpha] (str token "/" alpha))

(defn- token?
  "Whether `c` is a theme token string (\"text/white\"), which the renderer's color map
  resolves, rather than a CSS color."
  [c]
  (and (string? c) (some? (re-find #"^[a-z][a-z0-9-]*/" c))))

(defn- color-with-opacity
  "A color mapped from a plain fill or stroke (a token, when the mapping gives one) at `opacity`."
  [c opacity]
  (if (token? c) (token-with-alpha c opacity) (with-opacity c opacity)))

(defn fill-style
  "The fill for attrs: a mapped :data-fill token, else :fill (default black)."
  [{:keys [fill fill-opacity color-mapping data-fill] :or {fill "#000000"}}]
  (let [opacity (parse-num fill-opacity)]
    (if data-fill
      (if-let [mapped (when color-mapping (color-mapping data-fill))]
        (if opacity (with-opacity mapped opacity) mapped)
        (if opacity (token-with-alpha data-fill opacity) data-fill))
      (let [c (map-color fill color-mapping)]
        (if (and fill-opacity (< opacity 1)) (color-with-opacity c opacity) c)))))

(defn- defined-fill
  "A gradient defined earlier (by \"url(#id)\") or the plain fill."
  [attrs defs]
  (or (get defs (get attrs :fill "#000000")) (fill-style attrs)))

(defn set-fill! [^js ctx attrs] (set! (.-fillStyle ctx) (fill-style attrs)))

(defn- paints? [v] (when v (not= :none (keyword v))))

(defn- fill-shape! [^js ctx {:keys [fill fill-rule] :as attrs} defs]
  (when (not= :none (keyword fill))
    (set! (.-fillStyle ctx) (defined-fill attrs defs))
    (if fill-rule (.fill ctx (name (:fill-rule attrs))) (.fill ctx))))

(defn stroke-style [{:keys [stroke stroke-opacity color-mapping data-stroke]}]
  (let [opacity (parse-num stroke-opacity)]
    (cond
      data-stroke (if-let [mapped (when color-mapping (color-mapping data-stroke))]
                    (if opacity (with-opacity mapped opacity) mapped)
                    (if opacity (token-with-alpha data-stroke opacity) data-stroke))
      stroke (let [c (map-color stroke color-mapping)]
               (if (and stroke-opacity (< opacity 1)) (color-with-opacity c opacity) c)))))

(defn set-stroke! [^js ctx {:keys [stroke stroke-width stroke-dashoffset stroke-dasharray stroke-linecap stroke-linejoin] :as attrs}]
  (when (paints? stroke)
    (set! (.-strokeStyle ctx) (stroke-style attrs))
    (set! (.-lineWidth ctx) (or (parse-num stroke-width) 1))
    (set! (.-lineDashOffset ctx) (or (parse-num stroke-dashoffset) 0))
    (.setLineDash ctx (if stroke-dasharray (clj->js (parse-numbers stroke-dasharray)) #js []))
    (when stroke-linecap (set! (.-lineCap ctx) (name stroke-linecap)))
    (when stroke-linejoin (set! (.-lineJoin ctx) (name stroke-linejoin)))))

(defn- stroke-shape! [^js ctx attrs]
  (when (paints? (:stroke attrs))
    (set-stroke! ctx attrs)
    (.stroke ctx)))

(defn- new-path [^js ctx] (if (.-createPath2D ctx) (.createPath2D ctx) (js/Path2D.)))
(defn- path-from [^js ctx d] (if (.-createPath2D ctx) (.createPath2D ctx d) (js/Path2D. d)))

(defn rect-path!
  "Adds a (rounded) rect to the current path."
  [^js ctx {:keys [x y width height rx ry]}]
  (if (or rx ry)
    (let [x (num x) y (num y) w (num width) h (num height)
          rx (num (or rx ry)) ry (num (or ry rx))
          x2 (+ x w) y2 (+ y h)
          kx (* rx kappa) ky (* ry kappa)]
      (doto ctx
        (.moveTo (+ x rx) y)
        (.lineTo (- x2 rx) y)
        (.bezierCurveTo (- x2 kx) y x2 (+ y ky) x2 (+ y ry))
        (.lineTo x2 (- y2 ry))
        (.bezierCurveTo x2 (- y2 ky) (- x2 kx) y2 (- x2 rx) y2)
        (.lineTo (+ x rx) y2)
        (.bezierCurveTo (+ x kx) y2 x (- y2 ky) x (- y2 ry))
        (.lineTo x (+ y ry))
        (.bezierCurveTo x (+ y ky) (+ x kx) y (+ x rx) y)))
    (.rect ctx (num x) (num y) (num width) (num height))))

(defn circle-path! [^js ctx {:keys [cx cy r]}]
  (.arc ctx cx cy r 0 two-pi))

;; Transforms are parsed by the browser, through an SVG element.
(def ^:private transform-parser (delay (js/document.createElementNS "http://www.w3.org/2000/svg" "rect")))

(defn parse-transform
  "An SVG transform attribute -> DOMMatrix (or nil)."
  [s]
  (when s
    (let [el @transform-parser]
      (.setAttribute el "transform" s)
      (some-> (.consolidate (.. el -transform -baseVal)) .-matrix))))

(defn- apply-transform!
  "Applies transform attribute `s`; with `origin` (\"x y\", the transform-origin
  attribute) about that point, not about 0 0."
  ([^js ctx s] (apply-transform! ctx s nil))
  ([^js ctx s origin]
   (when-let [m (parse-transform s)]
     (let [[ox oy] (when (string? origin) (map js/parseFloat (str/split (str/trim origin) #"[ ,]+")))]
       (if (and ox oy (not (js/isNaN ox)) (not (js/isNaN oy)))
         (do (.translate ctx ox oy)
             (.transform ctx (.-a m) (.-b m) (.-c m) (.-d m) (.-e m) (.-f m))
             (.translate ctx (- ox) (- oy)))
         (.transform ctx (.-a m) (.-b m) (.-c m) (.-d m) (.-e m) (.-f m)))))))

(defn- clip-rect! [^js ctx {:keys [x y width height]}]
  (.beginPath ctx)
  (.rect ctx x y width height)
  (.clip ctx))

(defn- apply-clip! [^js ctx defs clip-path]
  (when clip-path
    (if-let [clip (get defs clip-path)]
      (if (map? clip) (.clip ctx (:path clip) (:fill-rule clip)) (.clip ctx clip))
      (js/console.warn "Missing clip path" clip-path))))

(defn- opacity! [^js ctx opacity] (when opacity (set! (.-globalAlpha ctx) opacity)))

(defn normalize
  "[tag attrs? & children] -> [tag attrs children]."
  [form]
  (let [tag (some-> (first form) keyword)
        attrs (second form)]
    (if (map? attrs)
      [tag attrs (drop 2 form)]
      [tag nil (rest form)])))

(defn- points! [^js ctx points close?]
  (let [[[x y] & more] (partition 2 (parse-numbers points))]
    (.beginPath ctx)
    (.moveTo ctx x y)
    (doseq [[x y] more] (.lineTo ctx x y))
    (when close? (.closePath ctx))))

;; ---------------------------------------------------------------------------
;; Fonts

(def ^:private last-font (volatile! nil))

(defn font-string
  "CSS font shorthand for text attrs (the last result is cached)."
  [{:keys [font-size font-weight font-family font-style] :as attrs}]
  (let [cached @last-font]
    (if (and cached (= (select-keys attrs [:font-size :font-weight :font-family :font-style]) (:key cached)))
      (:result cached)
      (let [result (str (if font-style (name font-style) "normal") " "
                        (cond (nil? font-weight) "normal" (keyword? font-weight) (name font-weight) :else (str font-weight))
                        " " font-size "px " font-family)]
        (vreset! last-font {:key (select-keys attrs [:font-size :font-weight :font-family :font-style]) :result result})
        result))))

;; ---------------------------------------------------------------------------
;; Images (drawn when loaded; :on-load is called once one finishes loading)

(defonce ^:private images (atom {}))

(defonce ^{:doc "Optional (fn [url]) returning a promise of the URL to load an image from
  instead of `url` (e.g. a blob: URL for an upload kept on the device), or
  nil to load `url` itself. Set by the host (local.portability)."}
  image-source
  (atom nil))

(defn- load-image [url]
  (-> (or (when-let [source @image-source] (source url)) (js/Promise.resolve url))
      (.then (fn [src]
               (js/Promise.
                (fn [resolve reject]
                  (let [img (js/Image.)]
                    (set! (.-crossOrigin img) "anonymous")
                    (set! (.-onload img) #(do (swap! images assoc url img) (resolve img)))
                    (set! (.-onerror img) #(do (swap! images assoc url :error) (reject %)))
                    (set! (.-src img) src))))))
      (.catch (fn [error] (swap! images assoc url :error) (throw error)))))

(defonce ^{:doc "key -> (fn [url success?]) returning a promise, run on every loaded image
  before the drawing that asked for it is told. Renderers register here to
  cache the image first. Original: BMf."}
  load-handlers (atom {}))

(defonce ^{:doc "key -> (fn [url]), run when an image is released. Original: DMf."}
  release-handlers (atom {}))

(defn- loaded
  "Runs the load handlers, then `on-load`. Original: CMf."
  [on-load url success?]
  (-> (js/Promise.all (clj->js (map (fn [f] (js/Promise.resolve (f url success?))) (vals @load-handlers))))
      (.catch (fn [_] nil))
      (.then #(when on-load (on-load url success?)))))

(defn release-image!
  "Forgets a loaded image. Original: EMf."
  [url]
  (swap! images dissoc url)
  (doseq [f (vals @release-handlers)] (f url))
  nil)

(defn image-failed?
  "Whether the image at `url` could not be loaded. Original: NQb."
  [url]
  (= :error (get @images url)))

(defn- loaded-image [on-load url]
  (when url
    (let [img (get @images url)]
      (cond
        (instance? js/Image img) img
        img nil
        :else (do (swap! images assoc url :loading)
                  (.then (load-image url) #(loaded on-load url true) #(loaded on-load url false))
                  nil)))))

(defn- aligned-rect
  "`size` scaled into `rect` per preserveAspectRatio (xMidYMid meet by default)."
  [{:keys [width height]} rect preserve]
  (if (and preserve (str/starts-with? preserve "none"))
    rect
    (let [[_ ax ay] (when preserve (re-find #"^x(Min|Mid|Max)Y(Min|Mid|Max)" preserve))
          slice? (and preserve (str/includes? preserve " slice"))
          s ((if slice? max min) (/ (:width rect) width) (/ (:height rect) height))
          w (* s width) h (* s height)
          x (case ax "Min" (:x rect) "Max" (- (+ (:x rect) (:width rect)) w) (+ (:x rect) (/ (- (:width rect) w) 2)))
          y (case ay "Min" (:y rect) "Max" (- (+ (:y rect) (:height rect)) h) (+ (:y rect) (/ (- (:height rect) h) 2)))]
      {:x x :y y :width w :height h})))

;; ---------------------------------------------------------------------------
;; Drawing hiccup

(defmulti draw-svg'
  "Draws one element; returns the (possibly extended) defs."
  (fn [_defs _ctx tag _attrs _children] tag))

(declare draw!)

(defn draw-children
  "Draws `forms` with inherited `attrs`; returns defs."
  [defs ^js ctx {:keys [tag-fns hover? hover-id] :as attrs} forms]
  (reduce
   (fn [defs form]
     (cond
       (vector? form)
       (let [[tag own children] (normalize form)
             ;; The transform of a picture is stored with string keys.
             own (if (and (map? own) (contains? own "transform"))
                   (assoc own :transform (get own "transform") :transform-origin (get own "transform-origin"))
                   own)
             isolate? (or (:transform own) (:opacity own) (:clip-path own) (:text-anchor own))
             _ (when isolate?
                 (.save ctx)
                 (apply-transform! ctx (:transform own) (:transform-origin own))
                 (opacity! ctx (:opacity own))
                 (apply-clip! ctx defs (:clip-path own)))
             hovered? (or hover? (and (some? hover-id) (= (:id own) hover-id)))
             merged (merge (dissoc attrs :transform) own)
             merged (if hovered?
                      (into (assoc merged :hover? true) (remove (comp nil? val)) (:hover-props own))
                      merged)
             result (if-let [f (get tag-fns tag)]
                      (f defs ctx tag merged children)
                      (draw-svg' defs ctx tag merged children))]
         (when isolate? (.restore ctx))
         result)
       (seq? form) (draw-children defs ctx attrs form)
       :else (do (when (some? form) (js/console.error "Unsupported SVG hiccup form" (pr-str form)))
                 defs)))
   defs forms))

(defn draw!
  "Draws `hiccup` onto `ctx`. Opts: :tag-fns {tag (fn [defs ctx tag attrs children])},
  :color-mapping, :on-load (called when an image loads), :hover-id."
  [ctx hiccup & {:as opts}]
  (draw-children {} ctx opts [hiccup]))

(defmethod draw-svg' :default [defs ctx tag attrs children]
  (let [n (name tag)
        dot (str/index-of n ".")]
    (if dot
      (draw-svg' defs ctx (keyword (subs n 0 dot)) (assoc attrs :class (subs n (inc dot))) children)
      (do (js/console.error "Unsupported SVG tag" (clj->js tag)) defs))))

(defmethod draw-svg' nil [_ _ _ _ _] nil)

(defmethod draw-svg' :g [defs ctx _ attrs children] (draw-children defs ctx attrs children))
(defmethod draw-svg' :defs [defs ctx _ attrs children] (draw-children defs ctx attrs children))
(defmethod draw-svg' :a [defs ctx _ attrs children] (draw-children defs ctx attrs children))

(defmethod draw-svg' :svg [defs ^js ctx _ {:keys [x y width height view-box viewBox] :or {x 0 y 0} :as attrs} children]
  (.save ctx)
  (try
    (let [vb (or view-box viewBox)]
      (.translate ctx x y)
      (when (and width height)
        (clip-rect! ctx {:x 0 :y 0 :width width :height height})
        (when vb
          (let [[vx vy vw vh] (map num (str/split vb #" "))]
            (if (and (pos? vw) (pos? vh))
              (do (.scale ctx (/ width vw) (/ height vh)) (.translate ctx (- vx) (- vy)))
              (js/console.error "Invalid view-box" (clj->js vb))))))
      (draw-children defs ctx attrs children))
    (finally (.restore ctx))))

(defmethod draw-svg' :rect [defs ^js ctx _ attrs _]
  (.beginPath ctx)
  (rect-path! ctx attrs)
  (fill-shape! ctx attrs defs)
  (stroke-shape! ctx attrs)
  defs)

(defmethod draw-svg' :ellipse [defs ^js ctx _ {:keys [cx cy rx ry] :as attrs} _]
  (.beginPath ctx)
  (.ellipse ctx cx cy rx ry 0 0 two-pi)
  (fill-shape! ctx attrs defs)
  (stroke-shape! ctx attrs)
  defs)

(defmethod draw-svg' :circle [defs ^js ctx _ attrs _]
  (.beginPath ctx)
  (circle-path! ctx attrs)
  (fill-shape! ctx attrs defs)
  (stroke-shape! ctx attrs)
  defs)

(defmethod draw-svg' :path [defs ^js ctx _ {:keys [d fill fill-rule] :as attrs} _]
  (let [path (path-from ctx d)]
    (when (not= :none (keyword fill))
      (set! (.-fillStyle ctx) (defined-fill attrs defs))
      (if fill-rule (.fill ctx path (name fill-rule)) (.fill ctx path)))
    (when (paints? (:stroke attrs))
      (set-stroke! ctx attrs)
      (.stroke ctx path))
    defs))

(defmethod draw-svg' :polygon [defs ctx _ attrs _]
  (points! ctx (:points attrs) true)
  (fill-shape! ctx attrs defs)
  (stroke-shape! ctx attrs)
  defs)

(defmethod draw-svg' :polyline [defs ctx _ attrs _]
  (points! ctx (:points attrs) false)
  (fill-shape! ctx attrs defs)
  (stroke-shape! ctx attrs)
  defs)

(defmethod draw-svg' :line [defs ^js ctx _ {:keys [x1 y1 x2 y2] :as attrs} _]
  (.beginPath ctx)
  (.moveTo ctx (num x1) (num y1))
  (.lineTo ctx (num x2) (num y2))
  (stroke-shape! ctx attrs)
  defs)

(defmethod draw-svg' :text [defs ctx _ attrs children]
  (draw-children defs ctx attrs (map #(if (string? %) [:tspan %] %) children)))

(defmethod draw-svg' :tspan [defs ^js ctx _ {:keys [x y text-anchor] :as attrs} children]
  (set! (.-font ctx) (font-string attrs))
  (set-fill! ctx attrs)
  (set! (.-textAlign ctx) (get text-align (or text-anchor :start) "left"))
  (.fillText ctx (apply str children) (num x) (num y))
  defs)

(defmethod draw-svg' :image [defs ^js ctx _ {:keys [x y width height xlink-href preserve-aspect-ratio on-load image-url-mapping] :as attrs} _]
  (if-not xlink-href
    (js/console.warn "Image without href" (clj->js attrs))
    (let [url (if image-url-mapping (image-url-mapping xlink-href) xlink-href)]
      (when-let [img (loaded-image on-load url)]
        (let [{:keys [x y width height]} (aligned-rect {:width (.-naturalWidth img) :height (.-naturalHeight img)}
                                                       {:x x :y y :width width :height height}
                                                       preserve-aspect-ratio)]
          (.drawImage ctx img x y width height)))))
  defs)

(defn- add-stops! [^js gradient stops color-mapping]
  (doseq [[tag {:keys [offset stop-color stop-opacity data-stop-color]}] stops]
    (when (= "stop" (name tag))
      (let [mapped (when (and data-stop-color color-mapping) (color-mapping data-stop-color))
            c (cond mapped (if stop-opacity (with-opacity mapped stop-opacity) mapped)
                    data-stop-color (if stop-opacity (token-with-alpha data-stop-color stop-opacity) data-stop-color)
                    :else (let [c (or stop-color "#FFFFFF")] (if stop-opacity (with-opacity c stop-opacity) c)))
            offset (if (string? offset)
                     (let [n (parse-num offset)] (if (str/ends-with? offset "%") (/ n 100) n))
                     offset)]
        (.addColorStop gradient offset c)))))

(defmethod draw-svg' :linearGradient [defs ^js ctx _ {:keys [id x1 y1 x2 y2 color-mapping gradientTransform]} children]
  (if (and (some? x1) (some? x2) (some? y1) (some? y2))
    (let [m (parse-transform gradientTransform)
          gradient (if m
                     (let [p1 (.matrixTransform (js/DOMPoint. x1 y1) m)
                           p2 (.matrixTransform (js/DOMPoint. x2 y2) m)]
                       (.createLinearGradient ctx (.-x p1) (.-y p1) (.-x p2) (.-y p2)))
                     (.createLinearGradient ctx x1 y1 x2 y2))]
      (add-stops! gradient children color-mapping)
      (assoc defs (str "url(#" id ")") gradient))
    (do (js/console.warn "Unable to render gradient: add x1, x2, y1, and y2") nil)))

(defmethod draw-svg' :radialGradient [defs ^js ctx _ {:keys [id cx cy r color-mapping gradientTransform]} children]
  (let [m (parse-transform gradientTransform)
        gradient (if m
                   (let [c (.matrixTransform (js/DOMPoint. cx cy) m)
                         o (.matrixTransform (js/DOMPoint. 0 0) m)
                         u (.matrixTransform (js/DOMPoint. 1 1) m)]
                     (.createRadialGradient ctx (.-x c) (.-y c) 0 (.-x c) (.-y c)
                                            (* (/ (+ (js/Math.abs (- (.-x u) (.-x o))) (js/Math.abs (- (.-y u) (.-y o)))) 2) r)))
                   (.createRadialGradient ctx cx cy 0 cx cy r))]
    (add-stops! gradient children color-mapping)
    (assoc defs (str "url(#" id ")") gradient)))

(defmulti clip-path-child (fn [_ctx tag _attrs] tag))

(defmethod clip-path-child :default [ctx tag attrs]
  (js/console.error "Unsupported clip path child" ctx tag (clj->js attrs))
  nil)
(defmethod clip-path-child :path [ctx _ attrs] (path-from ctx (:d attrs)))
(defmethod clip-path-child :rect [ctx _ attrs] (doto (new-path ctx) (rect-path! attrs)))
(defmethod clip-path-child :circle [ctx _ attrs] (doto (new-path ctx) (circle-path! attrs)))

(defmethod draw-svg' :clipPath [defs ^js ctx _ {:keys [id fill-rule]} children]
  (let [path (new-path ctx)]
    (doseq [child children]
      (let [[tag attrs] (normalize child)]
        (when-let [p (clip-path-child ctx tag attrs)]
          (if-let [m (parse-transform (:transform attrs))]
            (.addPath path p m)
            (.addPath path p)))))
    (assoc defs (str "url(#" id ")") (if fill-rule {:path path :fill-rule fill-rule} path))))

(defmethod draw-svg' :title [defs _ _ _ _] defs)
