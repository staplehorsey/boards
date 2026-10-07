(ns board.connector.model
  "Connector geometry: routing an elbow path, or a straight line (a smooth
  curve through its waypoints, :points), between two points, trimming it at
  the attached objects' outlines, and rendering it with its endpoints and
  label. Original: board.connector.* (routing, trimming, the :connector
  renderer at main.js:447157); paths go through the bundled Unipath library
  (geom/unipath.js).
  The elbow router is board.connector.model.elbow; thick (:fill deco) and
  dashed connectors draw as the original's yBd, lBd and nBd."
  (:require [board.table.model :as table-model]
            ["/geom/unipath.js" :as unipath]
            [board.attachment.model :as attachment]
            [board.link.object :as link]
            [board.object.outline :as outline]
            [board.connector.model.elbow :as elbow]
            [board.object.model.move :as move-model]
            [board.object.render :as render]
            [board.text.layout :as layout]
            [geom.paper :as paper]
            [theme.model.token :as token]))

(def ^:private corner-radius 15)
(def ^:private stroke-width 4)


(defn- unit [a b]
  (let [dx (- (:x b) (:x a)) dy (- (:y b) (:y a)) l (js/Math.hypot dx dy)]
    (if (zero? l) {:x 0 :y 0} {:x (/ dx l) :y (/ dy l)})))

(defn- circle-path
  "A circle as paper.js's Path.Circle draws it (from the right, clockwise,
  with the full kappa). Original: Rpb."
  [x y r]
  (let [k (* r 0.5522847498307936)]
    (paper/path [[[(+ x r) y] [0 (- k)] [0 k]] [[x (+ y r)] [k 0] [(- k) 0]]
                 [[(- x r) y] [0 k] [0 (- k)]] [[x (- y r)] [(- k) 0] [k 0]]]
                true)))

;; ---------------------------------------------------------------------------
;; Endpoints. Original: dBd and the crow's feet (ZAd, $Ad, aBd, bBd).

(def ^:private crows-feet
  "Endpoints drawn as open strokes. Original: DAd."
  #{:one-one :one-many :zero-many :zero-one})

(defn fill?
  "A thick connector (the :fill deco). Original: ix."
  [connector]
  (= :fill (get-in connector [:data :style :deco])))

(def ^:private label-padding
  "Room kept clear around the label. Original: O6b."
  {:left 4 :top 2 :right 4 :bottom 2})

(def ^:private label-background-padding
  "Room kept clear around a label with a background. Original: N6b."
  {:left 12 :top 8 :right 12 :bottom 8})

(defn label-background?
  "Whether the label has a background: set and the connector not filled.
  Original: L6b."
  [connector]
  (boolean (and (not (fill? connector)) (get-in connector [:data :style :bg-deco]))))

(defn label-padding-for
  "The room kept clear around the label. Original: mL / P6b's padding."
  [connector]
  (if (label-background? connector) label-background-padding label-padding))

(defn- end-trim
  "How far the drawn line stops short of an end. Original: mBd."
  [endpoint]
  (if (or (nil? endpoint) (crows-feet endpoint)) 1 stroke-width))

(defn- deg [{:keys [x y]}] (/ (* 180 (js/Math.atan2 y x)) js/Math.PI))

(defn- crows-foot
  "The strokes of a crow's foot at `end`, drawn along +x, `off` (GAd: 9 on
  thick connectors, else -1) out, and turned to `into` (the direction into
  the line)."
  [kind {ex :x ey :y} into off]
  (let [g (+ ex off) d ey
        line (fn [[x0 y0] [x1 y1]] (paper/path [[(+ g x0) (+ d y0)] [(+ g x1) (+ d y1)]] false))
        arc #(paper/arc-through [(+ g 2) (+ d 6)] [(+ g 7) d] [(+ g 2) (- d 6)])
        circle (fn [cx r] (circle-path (+ g cx) d r))
        parts (case kind
                :zero-one [(line [7 6] [7 -6]) (line [12 0] [2 0]) (circle 20 6)]
                :zero-many [(arc) (line [12 0] [2 0]) (circle 20 6)]
                :one-many [(line [14 6] [14 -6]) (arc) (line [12 0] [2 0])]
                :one-one [(line [14 6] [14 -6]) (line [7 6] [7 -6]) (line [12 0] [2 0])])]
    (paper/rotate (paper/compound parts) (deg into) ex ey)))

(defn- along [p u n] {:x (+ (:x p) (* n (:x u))) :y (+ (:y p) (* n (:y u)))})

(defn- rot [{:keys [x y]} a]
  (let [r (/ (* a js/Math.PI) 180) c (js/Math.cos r) s (js/Math.sin r)]
    {:x (- (* x c) (* y s)) :y (+ (* x s) (* y c))}))

(defn- endpoint-path
  "The path of endpoint `kind` at `end` (a point of the connector's path),
  `into` being the unit direction into the line and `at` the point a length
  along it; bigger on thick connectors (`fill?`), which also cap a plain
  end. Original: dBd."
  [kind {:keys [end into at]} fill?]
  (case kind
    (:arrow :fork)
    (let [n (if fill? 40 9)
          k (if fill? 36 38)
          v {:x (* n (:x into)) :y (* n (:y into))}
          c (merge-with + end (rot v k))
          k (merge-with + end (rot v (- k)))
          tri (paper/path [[(:x c) (:y c)] [(:x end) (:y end)] [(:x k) (:y k)]] true)]
      (if (= :arrow kind)
        tri
        (let [m {:x (- (/ (+ (:x c) (:x k)) 2) (:x end)) :y (- (/ (+ (:y c) (:y k)) 2) (:y end))}
              len (cond-> (js/Math.hypot (:x m) (:y m)) (not fill?) inc)
              a (along end (unit {:x 0 :y 0} m) (/ len 2))]
          (paper/rotate tri 180 (:x a) (:y a)))))
    :circle
    (let [r (if fill? 22 5) {:keys [x y]} (at r)]
      (circle-path x y r))
    :diamond
    (let [r (if fill? 23 6) {:keys [x y]} (at r)]
      (paper/rotate (paper/path [[(- x r) y] [x (- y r)] [(+ x r) y] [x (+ y r)]] true) (deg into) x y))
    nil
    (when fill?
      (let [c {:x (* 14 (:x into)) :y (* 14 (:y into))}
            a (merge-with + end (rot c 90))
            b (merge-with + end (rot c -90))]
        (paper/path [[(:x a) (:y a)] [(:x b) (:y b)]] false)))
    (crows-foot kind end into (if fill? 9 -1))))

(defn- up->paper
  "Unipath `u` as a stored path, numbers rounded to 5 decimals. Original:
  toPaperJSON (Bpb)."
  [u]
  (paper/from-json (js/JSON.stringify (unipath/toPaperJSON u 5))))

(defn- paper->up [p] (unipath/fromPaperJSON (js/JSON.parse (paper/->json p))))

(defn- ->pt [^js p] (when p {:x (.-x p) :y (.-y p)}))

(defn- bounds [^js u] (let [b (.-bounds u)] {:x (.-x b) :y (.-y b) :width (.-width b) :height (.-height b)}))

(defn- curve-end
  "An end of the line: where `curve` starts, the unit direction into the
  line there, and a fn giving the point a length along the curve. Original:
  UAd and pqb."
  [^js curve]
  (when curve
    {:end (->pt (.getPointAt curve 0))
     :into (->pt (.getTangentAt curve 0))
     :at #(->pt (.getPointAt curve %))}))

(defn- endpoint-bounds
  "The bounds of a crow's foot at an end (the connector's rect takes them in;
  other endpoints stay out of it). Original: uBd."
  [kind info fill?]
  (when (and info (crows-feet kind))
    (bounds (paper->up (endpoint-path kind info fill?)))))

(def ^:private zero-feet
  "Crow's feet with a circle, which the line is masked around. Original: EAd."
  #{:zero-one :zero-many})

(defn- clip-id [connector] (str "conn-clip-" (:item-id connector)))

(defn- clip-defs
  "The mask cutting the line under the circles of zero-* ends: the rect, with
  a 4px hole 19px into each such end. Original: the connector renderer's
  conn-clip defs and VAd."
  [connector rect ends]
  (let [{:keys [x y width height]} rect
        hole (fn [[kind {:keys [end into]}]]
               (when (zero-feet kind)
                 (let [cx (+ (:x end) (* 19 (:x into))) cy (+ (:y end) (* 19 (:y into)))]
                   (str "M" cx "," cy " m-4,0 a4,4 0 1,0 8,0 a4,4 0 1,0 -8,0 Z"))))]
    [:defs [:clipPath {:id (clip-id connector)}
            [:path {:d (apply str "M" x "," y " H" (+ x width) " V" (+ y height) " H" x " Z " (keep hole ends))
                    :fill "black" :fill-rule "evenodd"}]]]))

(defn- endpoint-gfx
  "The drawn endpoint, or nil; a thick connector's crow's feet stroke in
  the text color (`auto`, [token css]). Original: eBd."
  [kind info tok col clip fill? [atok acol]]
  (when info
    (when-let [p (endpoint-path kind info fill?)]
      (let [d (paper/path-data p 5)]
        (if (crows-feet kind)
          [:path {:clip-path (when (and (zero-feet kind) (not fill?)) clip) :d d
                  :data-stroke (if fill? atok tok) :fill "rgba(0,0,0,0)" :stroke (if fill? acol col)
                  :stroke-linecap :round :stroke-linejoin :round :stroke-width stroke-width}]
          [:path {:stroke col :fill col :stroke-linejoin :round :clip-path nil :data-fill tok
                  :stroke-linecap :round :stroke-width (if fill? 4 2) :d d :data-stroke tok}])))))

(defn- foot-base
  "The filled shape under a thick connector's crow's foot. Original: YAd."
  [kind {:keys [end into]} tok col]
  (when (and end (crows-feet kind))
    (let [{:keys [x y]} end
          g (if (#{:one-one :one-many} kind) -11 0)
          a (deg into)
          r (paper/rotate (paper/path [[x (- y 16)] [(+ x 29 g) (- y 16)] [(+ x 29 g) (+ y 16)] [x (+ y 16)]] true) a x y)
          c (paper/rotate (circle-path (+ 20 x g 9) y 16) a x y)]
      [:path {:d (paper/path-data (paper/compound [r c]) 5) :data-fill tok :fill col}])))

(defn- grown-rect
  "`bounds` rounded out to whole units and grown by `k`. Original: fBd with
  $W.xq and Sq."
  [{:keys [x y width height]} k]
  {:x (js/Math.floor (- x k)) :y (js/Math.floor (- y k))
   :width (js/Math.ceil (+ width (* 2 k))) :height (js/Math.ceil (+ height (* 2 k)))})

(defn- union-bounds [a b]
  (if-not b
    a
    (let [x (min (:x a) (:x b)) y (min (:y a) (:y b))]
      {:x x :y y
       :width (- (max (+ (:x a) (:width a)) (+ (:x b) (:width b))) x)
       :height (- (max (+ (:y a) (:height a)) (+ (:y b) (:height b))) y)})))

(def ^:private plain-ends
  "Endpoints a thick line stops short of. Original: hBd."
  (complement #{:one-one :one-many :zero-many :fork :zero-one}))

(defn- thick-line
  "A thick connector's line (from `cont`, the uncut trimmed path) and the
  rounded rect behind its label. Original: lBd."
  [connector ^js cont tok col text-rect]
  (let [{:keys [from-endpoint to-endpoint]} (:data connector)
        k 32
        ^js p (cond-> cont
                (and from-endpoint (plain-ends from-endpoint)) (.trim k)
                (and to-endpoint (plain-ends to-endpoint)) (.trim (- k)))]
    [:g
     [:path {:d (.toSVGPathData p) :fill :none :stroke-linecap :butt :stroke-linejoin :miter
             :stroke-width k :data-stroke tok :stroke col}]
     (when (pos? (:width text-rect))
       (let [{:keys [x y width height]} text-rect
             r {:x x :y (- y 4) :width width :height (+ height 4 4)}
             t (js/Math.round (/ (:height r) 2))]
         [:rect (assoc r :x (- (:x r) t) :width (+ (:width r) (* 2 t)) :rx t :ry t :data-fill tok :fill col)]))]))

(defn- ends-and-gfx
  "The rect and gfx of `connector`: its line (`drawn`, the trimmed path
  `cont` cut around the label), its endpoints and its label (`label`'s
  result), if any. Original: yBd's drawing."
  [connector ^js drawn ^js cont tok col theme & [{:keys [text-rect content]}]]
  (let [{:keys [from-endpoint to-endpoint style]} (:data connector)
        fill? (fill? connector)
        color (:color style :silver)
        auto [(token/token-str :text-auto color) (token/token->csscol :text-auto color theme :light)]
        from (curve-end (.-firstCurve cont))
        to (curve-end (some-> (.-lastCurve cont) .reversed))
        k (if fill? 32 stroke-width)
        rect (grown-rect (-> (bounds cont)
                             (union-bounds (endpoint-bounds from-endpoint from fill?))
                             (union-bounds (endpoint-bounds to-endpoint to fill?))
                             (union-bounds text-rect))
                         k)
        clip (when (and (not fill?) (some zero-feet [from-endpoint to-endpoint])) (str "url(#" (clip-id connector) ")"))]
    {:rect rect
     :gfx (cond-> (if fill?
                    [:g {}
                     [:rect (assoc rect :pointer-events :none :fill "rgba(0,0,0,0)")]
                     (thick-line connector cont tok col text-rect)
                     (foot-base from-endpoint from tok col)
                     (endpoint-gfx from-endpoint from tok col clip true auto)
                     (foot-base to-endpoint to tok col)
                     (endpoint-gfx to-endpoint to tok col clip true auto)]
                    (let [line (.trim ^js (.trim drawn (end-trim from-endpoint)) (- (end-trim to-endpoint)))]
                      [:g {} (when clip (clip-defs connector rect [[from-endpoint from] [to-endpoint to]]))
                       [:path (cond-> {:d (.toSVGPathData ^js line) :fill :none :clip-path clip :stroke-linecap :round
                                       :stroke-linejoin :round :stroke-width stroke-width :data-stroke tok :stroke col}
                                (= :dashes (:deco style)) (assoc :stroke-dasharray "12, 10" :stroke-dashoffset 0))]
                       (endpoint-gfx from-endpoint from tok col clip false auto)
                       (endpoint-gfx to-endpoint to tok col clip false auto)]))
            ;; The label's background, behind its text. Original: yBd's white rect (P6b).
            (and content (label-background? connector))
            (conj (let [{:keys [left top right bottom]} label-background-padding
                        {:keys [x y width height]} text-rect]
                    [:rect {:x (- x left) :y (- y top) :width (+ width left right) :height (+ height top bottom)
                            :rx 3 :ry 3 :data-fill (token/token-str :bg :white)
                            :fill (token/token->csscol :bg :white theme :light)}]))
            content (conj content))}))

;; ---------------------------------------------------------------------------
;; The label. Original: tBd.

(def ^:private label-font-size 18)

(defn- in-rect? [{:keys [x y width height]} {px :x py :y}]
  (and (<= x px (+ x width)) (<= y py (+ y height))))

(defn- without-rect
  "`path` without its parts inside `rect`. Original: wAd with uAd."
  [^js path rect]
  (let [len (.-length path)
        offsets (concat [0] (distinct (map #(.-pathOffset ^js %) (.getIntersections path (unipath/Unipath.rectangle (clj->js rect)))))
                        [len])
        inside (sort-by first (filter (fn [[a b]] (and (> b a) (in-rect? rect (->pt (.getPointAt path (/ (+ a b) 2))))))
                                      (partition 2 1 offsets)))
        kept (second (reduce (fn [[k out] [m g]] [(max k g) (if (> m k) (conj out [k m]) out)])
                             [0 []] (concat inside [[len len]])))]
    (cond (empty? inside) path
          (= 1 (count kept)) (let [[a b] (first kept)] (.slice path a b))
          :else (apply unipath/Unipath.compound (map (fn [[a b]] (.slice path a b)) kept)))))

(defn sibling-label-rects
  "The rects (with the label's padding) of the labels of the other connectors
  attached to the objects `connector` is attached to, among the board's
  `items`. Original: K$c with P6b."
  [items connector]
  (let [{:keys [from-id to-id]} (:data connector)
        {:keys [left top right bottom]} label-padding]
    (when (or from-id to-id)
      (vec (for [[id o] items
                 :let [{:keys [text-rect] :as data} (:data o)]
                 :when (and (not= id (:item-id connector)) (not (:deleted o))
                            (= :connector (:object-type data)) text-rect
                            (or (and from-id (or (= from-id (:from-id data)) (= from-id (:to-id data))))
                                (and to-id (or (= to-id (:from-id data)) (= to-id (:to-id data))))))]
             {:x (- (:x text-rect) left) :y (- (:y text-rect) top)
              :width (+ (:width text-rect) left right) :height (+ (:height text-rect) top bottom)})))))

(defn items-siblings
  "A fn giving the sibling label rects of a connector among board `items`,
  for route and reroute."
  [items]
  (fn [connector] (sibling-label-rects items connector)))

(defn- cut-around
  "`path` without the parts inside any of `rects`."
  [^js path rects]
  (reduce (fn [^js p rect]
            (let [parts (mapcat #(let [^js c (without-rect % rect)] (.subpaths c)) (.subpaths p))]
              (cond (empty? parts) p
                    (= 1 (count parts)) (first parts)
                    :else (apply unipath/Unipath.compound parts))))
          path rects))

(defn- label
  "The label of `connector` along `path` (the trimmed, continuous path):
  its rect around the text anchor, the path with the line cut around it,
  and its text gfx; nil without text. When the cut leaves only stubs, the
  label goes beside the path, which stays whole.
  The line is also cut around the labels of the other connectors at its two
  objects (K$c, see `sibling-label-rects`; the board's connectors come in as `siblings`)."
  [connector ^js path theme]
  (when (or (render/has-text? connector) (get-in connector [:data :label-placeholder?]))
    (let [{ax :x ay :y} (get-in connector [:data :text-anchor])
          text? (render/has-text? connector)
          color (get-in connector [:data :style :color] :silver)
          ;; A text color of its own, picked in the label's context bar. Original: vL.
          text-color (get-in connector [:data :style :text-color] :default)
          [text-token text-key] (if (= :default text-color) [:text color] [:text-col text-color])
          ;; The size, and the side of the anchor, its style says (the middle by default). Original:
          ;; tBd with tQc.
          size (get render/text-font-sizes (get-in connector [:data :style :font-size]) label-font-size)
          x-align (get-in connector [:data :style :text-align] :center)
          y-align (get-in connector [:data :style :vertical-align] :center)
          {:keys [left top right bottom]} (label-padding-for connector)
          laid (when text? (render/lay-out connector size nil))
          lines (mapcat :lines laid)
          ;; An empty label being edited keeps room for its "Add text" hint.
          w (if text? (layout/text-width lines) (layout/measure "Add text" size))
          h (* (layout/line-height size) (if text? (count lines) 1))
          r {:x (case x-align :left (+ ax left) :right (- ax w right) (- ax (/ w 2)))
             :y (case y-align :top (+ ay top) :bottom (- ay h bottom) (- ay (/ h 2)))
             :width w :height h}
          split (without-rect path {:x (- (:x r) left) :y (- (:y r) top)
                                    :width (+ w left right) :height (+ h top bottom)})
          parts (.subpaths ^js split)
          stub? #(or (nil? %) (< (.-length ^js %) 10)) ; nothing left of the line is no line either
          [r path] (if (and (stub? (first parts)) (stub? (last parts)))
                     (let [b (bounds path)]
                       [(if (< (:height b) (:width b))
                          (assoc r :x (- (+ (:x b) (/ (:width b) 2)) (/ w 2)) :y (- (:y b) h 10))
                          (assoc r :x (+ (:x b) (:width b) 10) :y (- (+ (:y b) (/ (:height b) 2)) (/ h 2))))
                        path])
                     [r split])]
      {:text-rect r
       :path path
       :content (when text?
                  (render/text-gfx laid (:y r) size
                                   (fn [line] (+ (:x r) (case x-align :left 0 :right (- w (:width line)) (/ (- w (:width line)) 2))))
                                   [(token/token-str text-token text-key) (token/token->csscol text-token text-key theme :light)]))})))

;; ---------------------------------------------------------------------------
;; Trimming at the attached objects. Original: SAd and its helpers.

(def ^:private outline
  "The outline a connector is trimmed at. Original: ADc."
  outline/outline)

(defn- near-edge?
  "Whether the end at `rel` of `object` lies within 12 of its edges.
  Original: W6b."
  [object {:keys [rx ry]}]
  (when-let [{:keys [x y width height]} (get-in object [:data :rect])]
    (let [px (+ x (* rx width)) py (+ y (* ry height))]
      (or (< (js/Math.abs (- (js/Math.abs (- py (+ y (/ height 2)))) (/ height 2))) 12)
          (< (js/Math.abs (- (js/Math.abs (- px (+ x (/ width 2)))) (/ width 2))) 12)))))

(defn trim-at?
  "Whether the end at `object` (at `rel`) stops at its outline: not when the
  other end's object sits inside it, and for images and frames only when
  the end is near their edge (so do attachments showing an image, and links
  that are cards with the page's picture). Original: trim-connector? (RAd)."
  [object other rel]
  (boolean
   (and object
        (not (and (:item-id object)
                  (= (get-in other [:data :parent-object-id]) (:item-id object))))
        (if (or (#{:image :frame} (get-in object [:data :object-type]))
                (and (= :attachment (get-in object [:data :object-type])) (attachment/image? object))
                (and (= :link (get-in object [:data :object-type])) (link/card? object)))
          (near-edge? object rel)
          true))))

(defn- crossings
  "The offsets along `path` where it crosses `object`'s outline, both moved
  so the object's center is the origin. Original: PAd."
  [^js path object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        dx (- (+ x (/ width 2))) dy (- (+ y (/ height 2)))
        p (.translate path dx dy)
        o (.translate (outline object) dx dy)]
    {:offsets (vec (distinct (map #(.-pathOffset ^js %) (.getIntersections p o)))) :path p :outline o}))

(defn- first-exit
  "Of the crossing `offsets`, from index `i` stepping by `step`, the first
  after which the path stays outside. Original: QAd."
  [offsets ^js path ^js outline i step]
  (loop [i i]
    (let [next (get offsets (+ i step))]
      (if (and next (.contains outline (.getPointAt path (/ (+ (offsets i) next) 2))))
        (recur (+ i step))
        (offsets i)))))

(def ^:private endpoint-room
  "Endpoints' room on the line. Original: JAd."
  {:arrow 8})

(def ^:private thick-endpoint-room
  "Original: IAd."
  {:arrow 38})

(defn- trim-path
  "`path` cut back to where it leaves the attached objects, 8 out (10 when
  thick), keeping room for the endpoints. Original: SAd."
  [^js path connector from-object to-object]
  (let [{:keys [from-rel to-rel from-endpoint to-endpoint]} (:data connector)
        gap (if (fill? connector) 10 8)
        endpoint-room (if (fill? connector) thick-endpoint-room endpoint-room)
        len (.-length path)
        start (if (trim-at? from-object to-object from-rel)
                (let [{:keys [offsets path outline]} (crossings path from-object)]
                  (if (and (seq offsets) (not (:locked? from-rel)))
                    (+ (first-exit offsets path outline 0 1) gap)
                    gap))
                0)
        end (if (trim-at? to-object from-object to-rel)
              (let [{:keys [offsets path outline]} (crossings path to-object)]
                (if (and (seq offsets) (not (:locked? to-rel)))
                  (- (first-exit offsets path outline (dec (count offsets)) -1) gap)
                  (- len gap)))
              len)
        room (+ 4 (get endpoint-room from-endpoint 0) (get endpoint-room to-endpoint 0))
        cut (fn [a b] (.trim (.trim path a) (- b len)))]
    (cond
      (<= (+ start room) end) (cut start end)
      (<= room len) (let [mid (/ (+ start end) 2) a (- mid (/ room 2)) b (+ mid (/ room 2))]
                      (cond (< a 0) (cut 0 room)
                            (< len b) (cut (- len room) len)
                            :else (cut a b)))
      :else path)))

(defn- text-anchor
  "The label's anchor: at its saved offset along `path` (:abs from the start,
  or from the end when negative, else :rel of the length, half by default),
  rounded. Original: yAd."
  [connector ^js path]
  (let [{:keys [abs rel] :as anchor} (get-in connector [:data :text-anchor])
        len (.-length path)
        offset (cond (and abs (pos? abs) (<= abs len)) abs
                     (and abs (neg? abs) (<= (- abs) len)) (+ len abs)
                     :else (* len (or rel 0.5)))
        {:keys [x y]} (->pt (.getPointAt path offset))]
    (merge anchor {:x (js/Math.round x) :y (js/Math.round y)})))

(defn- point-offsets
  "Waypoints with their offset along `path` and their index. Original: gBd."
  [points ^js path]
  (vec (map-indexed (fn [i p] (assoc p :offset (.getOffsetOf path (clj->js (select-keys p [:x :y]))) :segment i))
                    points)))

(defn- route-straight
  "A straight connector, or a smooth curve through its waypoints (:points).
  Original: QDd's straight branch with yBd."
  [connector from-object to-object theme siblings]
  (let [{:keys [from-pos to-pos style points]} (:data connector)
        pt (fn [{:keys [x y]}] #js {:x x :y y})
        base (if (empty? points)
               (unipath/Unipath.line (pt from-pos) (pt to-pos))
               (.smooth (unipath/Unipath.fromPoints (into-array (map pt (concat [from-pos] points [to-pos]))))
                        #js {:type "continuous"}))
        trimmed (trim-path base connector from-object to-object)
        color (:color style :silver)
        tok (token/token-str :bg color)
        col (token/token->csscol :bg color theme :light)
        anchored (assoc-in connector [:data :text-anchor] (text-anchor connector trimmed))
        lab (label anchored trimmed theme)
        drawn (cut-around (or (:path lab) trimmed) (when siblings (siblings connector)))]
    (update anchored :data #(-> (merge % {:baseline-path (up->paper base)
                                          :untrimmed-path (up->paper base)
                                          :path (up->paper drawn)
                                          :cont-path (up->paper trimmed)
                                          :points (point-offsets points trimmed)
                                          :text-rect (:text-rect lab)}
                                       (ends-and-gfx connector drawn trimmed tok col theme lab))
                                (dissoc :edges)))))

(defn- round1 [n] (/ (js/Math.round (* n 10)) 10))

(defn end-pos
  "The position of an attached end: `rel` within `rect`; an end locked to an
  actor's lifeline (:dy) is that far below the rect's top. Original: rel->abs
  (oF) and its :sd-actor method."
  [rect {:keys [rx ry dy]}]
  {:x (+ (:x rect) (* rx (:width rect)))
   :y (if (some? dy) (+ (:y rect) dy) (+ (:y rect) (* ry (:height rect))))})

(defn end-center
  "Where an end is: at its rel within the attached object, with the axis
  (:rel-axis, the rel's :a or the nearer sides') and the side (:dir) it
  leaves by, none from the center; the object's center without a rel; the
  saved position when unattached. Original: NDd with GDd and HDd."
  [object rel pos]
  (if object
    (when-let [r (get-in object [:data :rect])]
      (if rel
        (let [{:keys [rx ry a dy]} rel
              ry (if (some? dy) 0.5 ry)
              p (end-pos r rel)
              axis (or a (if (< (* (min ry (- 1 ry)) (:height r)) (* (min rx (- 1 rx)) (:width r))) :y :x))
              center? (and (number? rx) (number? ry) (= 0.5 (round1 rx)) (= 0.5 (round1 ry)))]
          (assoc p :rel-axis axis
                 :dir (when-not center?
                        (if (= :x axis)
                          (cond (< rx 0.5) :left (> rx 0.5) :right)
                          (cond (< ry 0.5) :up (> ry 0.5) :down)))))
        (or (get-in object [:data :center])
            {:x (+ (:x r) (/ (:width r) 2)) :y (+ (:y r) (/ (:height r) 2))})))
    pos))

(defn- route-elbow
  "An elbow connector: its runs routed (elbow/routed-edges), its baseline
  through them from end to end, trimmed at the objects and rounded.
  Original: QDd's elbow branch and yBd."
  [connector from-object to-object theme siblings]
  (let [{:keys [from-id to-id from-pos to-pos style from-rel to-rel]} (:data connector)
        fc (end-center from-object from-rel from-pos)
        tc (end-center to-object to-rel to-pos)
        connector (cond-> connector
                    (and from-id from-rel fc) (assoc-in [:data :from-pos] (select-keys fc [:x :y]))
                    (and to-id to-rel tc) (assoc-in [:data :to-pos] (select-keys tc [:x :y])))
        routed (elbow/routed-edges connector {:from-object (or (:block-whole from-object) from-object) :to-object (or (:block-whole to-object) to-object)
                                              :from-center fc :to-center tc}
                                   trim-at?)
        {base :points edges :edges} (elbow/baseline routed fc tc)
        color (:color style :silver)
        tok (token/token-str :bg color)
        col (token/token->csscol :bg color theme :light)
        pts (fn [ps] (paper/path (map (fn [{:keys [x y]}] [x y]) ps) false))
        base-up (unipath/Unipath.fromPoints (into-array (map (fn [{:keys [x y]}] #js {:x x :y y}) base)))
        ;; Trimmed at the objects' outlines, then rounded. Original: yBd.
        ^js trimmed (.roundCorners ^js (trim-path base-up connector from-object to-object)
                                   (if (fill? connector) 40 corner-radius))
        anchored (assoc-in connector [:data :text-anchor] (text-anchor connector trimmed))
        lab (label anchored trimmed theme)
        ^js drawn (cut-around (or (:path lab) trimmed) (when siblings (siblings connector)))]
    (update anchored :data merge
            {:baseline-path (pts base)
             :untrimmed-path (up->paper (.roundCorners ^js base-up corner-radius))
             :path (up->paper drawn)
             :cont-path (up->paper trimmed)
             :edges edges
             :text-rect (:text-rect lab)}
            (ends-and-gfx connector drawn trimmed tok col theme lab))))

(defn route
  "`connector` with its paths, rect and gfx computed from :from-pos/:to-pos
  (and its waypoints) and the attached objects. `siblings` (a fn from a
  connector to the label rects of the others at its objects, see
  `items-siblings`) cuts its line around those labels."
  ([connector from-object to-object theme] (route connector from-object to-object theme nil))
  ([connector from-object to-object theme siblings]
   (if (= :straight (get-in connector [:data :connector-type]))
     (route-straight connector from-object to-object theme siblings)
     (route-elbow connector from-object to-object theme siblings))))

(defn path-length
  "The length of stored path `p`."
  [p]
  (.-length ^js (paper->up p)))

(defn point-at
  "The point `offset` along stored path `p`."
  [p offset]
  (->pt (.getPointAt ^js (paper->up p) offset)))

(defn nearest-offset
  "The offset along stored path `p` nearest `pos`. Original: dLg."
  [p {:keys [x y]}]
  (.getOffsetOf (paper->up p) #js {:x x :y y}))

(defn untrimmed-part
  "The part of the untrimmed path from its start (or its end, `reverse?`) to
  where it comes nearest `pos`, as a unipath. Original: moh."
  [untrimmed pos reverse?]
  (let [u (cond-> (paper->up untrimmed) reverse? .reverse)]
    (.slice u 0 (.-pathOffset (.getNearestLocation u #js {:x (:x pos) :y (:y pos)})))))

(defn anchors
  "A straight connector's anchor handles: its ends and waypoints (by
  :segment), then handles between them (without one), halfway along the
  untrimmed path, beside the label when that is in the way, and not within
  `r` of an anchor. Original: soh."
  [connector r]
  (when-let [u (some-> (get-in connector [:data :untrimmed-path]) paper->up)]
    (let [first-pt (->pt (.. u -firstSegment -point))
          last-pt (->pt (.. u -lastSegment -point))
          text-rect (get-in connector [:data :text-rect])
          around (when text-rect (-> text-rect (update :x - r) (update :y - r) (update :width + (* 2 r)) (update :height + (* 2 r))))
          inside? (fn [{:keys [x y]} {rx :x ry :y :keys [width height]}]
                    (and (<= rx x (+ rx width)) (<= ry y (+ ry height))))
          ends (concat [(assoc first-pt :segment :from :offset 0)]
                       (get-in connector [:data :points])
                       [(assoc last-pt :segment :to :offset (.-length u))])
          stops (delay (sort (concat (when text-rect
                                       (map #(.-pathOffset ^js %) (.getIntersections u (unipath/Unipath.rectangle (clj->js text-rect)))))
                                     (map :offset ends))))
          finite? #(and (number? %) (js/isFinite %))
          mids (mapcat (fn [[a b]]
                         (when (and (finite? a) (finite? b) (< a b))
                           (let [m (->pt (.getPointAt u (/ (+ a b) 2)))]
                             (if (and around (inside? m around))
                               (remove #(inside? % around)
                                       (map #(->pt (.getPointAt u %))
                                            [(/ (+ a (apply min (filter #(< a %) @stops))) 2)
                                             (/ (+ b (apply max (filter #(< % b) @stops))) 2)]))
                               [m]))))
                       (partition 2 1 (map :offset ends)))]
      (concat ends
              (remove (fn [m] (some #(<= (js/Math.hypot (- (:x %) (:x m)) (- (:y %) (:y m))) r) ends)) mids)))))

(defn block-id-at
  "The block of `object` at board point `pos` that connectors attach to
  instead of the object (a table's cell, [row-id col-id]), if it has blocks."
  [object pos]
  (when (= :fresh-table (get-in object [:data :object-type]))
    (table-model/cell-at object pos)))

(defn block-object
  "`object` as its block `block-id`: the same object with the block's rect,
  its :block-id and the whole object as :block-whole (the elbow's runs go by it,
  the end and the trimming by the block). Without a block (or one that is gone) the object."
  [object block-id]
  (if (and object block-id (= :fresh-table (get-in object [:data :object-type])))
    (let [[row col] block-id
          rect (table-model/cell-rect object row col)]
      (if (every? number? (vals rect))
        (-> object (assoc :block-id block-id :block-whole object) (assoc-in [:data :rect] rect))
        object))
    object))

(defn attached?
  "Whether `connector` is attached to object `id`."
  [connector id]
  (let [{:keys [from-id to-id]} (:data connector)]
    (or (= id from-id) (= id to-id))))

(defn reroute
  "Re-routes `connector` for its attached objects as they are now (`lookup`
  gives an object by id); `siblings` as for `route`."
  ([connector lookup theme] (reroute connector lookup theme nil))
  ([connector lookup theme siblings]
  (let [{:keys [from-id to-id from-rel to-rel from-block-id to-block-id]} (:data connector)
        from (when from-id (block-object (lookup from-id) from-block-id))
        to (when to-id (block-object (lookup to-id) to-block-id))
        from-rect (get-in from [:data :rect])
        to-rect (get-in to [:data :rect])
        c (cond-> connector
            (and from-rect from-rel) (assoc-in [:data :from-pos] (end-pos from-rect from-rel))
            (and to-rect to-rel) (assoc-in [:data :to-pos] (end-pos to-rect to-rel)))]
    (route c from to theme siblings))))

(defmethod move-model/snapping-rect :connector [object]
  ;; Its baseline's bounds.
  (some-> (get-in object [:data :baseline-path]) paper->up bounds))

(defmethod move-model/translate-object :connector [object {dx :x dy :y :as delta}]
  ;; Its ends, waypoints and label anchor move too.
  (let [shift (fn [p] (when p (-> p (update :x + dx) (update :y + dy))))
        moved ((get-method move-model/translate-object :default) object delta)]
    (if (and (zero? dx) (zero? dy))
      moved
      (update moved :data
              (fn [{:keys [points] :as data}]
                (cond-> data
                  (:from-pos data) (update :from-pos shift)
                  (:to-pos data) (update :to-pos shift)
                  (:text-anchor data) (update :text-anchor shift)
                  (seq points) (update :points #(mapv shift %))
                  (paper/path? (:baseline-path data)) (update :baseline-path paper/translate dx dy)
                  (paper/path? (:untrimmed-path data)) (update :untrimmed-path paper/translate dx dy)
                  (paper/path? (:cont-path data)) (update :cont-path paper/translate dx dy)))))))

(defmethod render/render-object :connector [object {:keys [theme lookup siblings]}]
  (if lookup (reroute object lookup theme siblings) object))
