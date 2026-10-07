(ns board.clipboard.apps.figma
  "Pasting what FigJam wrote on the clipboard (read by board.clipboard.apps.figma.read, its nodes put in
  order by board.clipboard.apps.figma.model). Sticky notes are sticky notes, shapes with text are
  shapes of the kind they are (a hexagon, a cylinder, a pill, ...), text is text, sections and frames
  are frames and groups are groups; connectors join the objects they were drawn between (straight, elbow
  or through the points of a curve). What lies in a section, frame or group is placed in it. Text keeps
  its bold, italic, strikethrough and links, its headings and lists, and its size is the nearest the
  object has. Colors go to the theme's nearest (board.clipboard.apps.palette). A shape turned off the
  quarter turns is drawn straight, in the place it takes.
  TODO(port): what needs more of the original: tables, code blocks, pen and highlighter drawings,
  speech bubbles, link and embed widgets, stamps and icons (from the components they are instances of),
  pictures and mind maps (which are left out).
  Original: HEf with vEf, FEf, AEf, RDf, pEf, ODf and QDf (main.js:258968-259750, 469757-469760)."
  (:require [board.clipboard.apps.build :as build]
            [board.clipboard.apps.connector :as connector]
            [board.clipboard.apps.figma.model :as model]
            [board.clipboard.apps.figma.read :as read]
            [board.clipboard.apps.figma.text :as text]
            [board.clipboard.apps.palette :as palette]
            [board.editor.state :as editor]
            [board.movable.state.add :as movable-add]
            [board.object.model :as object-model]
            [board.simple-note.state :as simple-note]
            [board.text.state :as text-state]
            [geom.rect :as rect]
            [theme.state]
            [uni.flow :as flow]))

(def read-clip
  "What a clipboard ({:text :html}) holds of FigJam nodes, see board.clipboard.apps.figma.read."
  read/read-clip)

(def ^:private finite? rect/finite-number?)

;; ---------------------------------------------------------------------------
;; Colors

(defn- visible? [paint] (and (not= false (:visible paint)) (not= 0 (:opacity paint))))

(defn- first-paint
  "The first of `paints` that shows. Original: PDf."
  [paints]
  (first (filter #(and (visible? %) (not= 0 (get-in % [:color :a]))) paints)))

(defn- css-of
  "\"#rrggbb\" of a solid paint, \"\" (a color that matches nothing) for any other, nil for no paint.
  Original: QDf."
  [paint]
  (when paint
    (let [{:keys [r g b]} (:color paint)]
      (if (and (= "SOLID" (:type paint)) (every? finite? [r g b]))
        (str "#" (apply str (map (fn [v] (.padStart (.toString (js/Math.round (* 255 (max 0 (min 1 v)))) 16) 2 "0")) [r g b])))
        ""))))

(defn- key-of [theme css candidates]
  (when (seq css) (:key (palette/match theme css candidates))))

;; ---------------------------------------------------------------------------
;; Objects

(def ^:private shape-types
  "The shape each of FigJam's shapes is. Original: uEf."
  {"TRIANGLE_DOWN" :triangle "DIAMOND" :diamond "PENTAGON" :hexagon "SPEECH_BUBBLE" :annotation
   "PARALLELOGRAM_LEFT" :flipped-parallelogram "STAR" :star "ENG_DATABASE" :cylinder
   "PARALLELOGRAM_RIGHT" :parallelogram "ROUNDED_RECTANGLE" :pill "ELLIPSE" :ellipse "OCTAGON" :hexagon
   "SUMMING_JUNCTION" :ellipse "ENG_QUEUE" :cylinder "TRAPEZOID" :trapezoid "OR" :ellipse
   "TRIANGLE_UP" :triangle "SQUARE" :rect "HEXAGON" :hexagon})

(def ^:private endpoints
  "The endpoint each of FigJam's connector caps is. Original: CEf."
  {"ERD_MANY" :one-many "DIAMOND_FILLED" :diamond "ERD_ONE_OR_MORE" :one-many "ERD_EXACTLY_ONE" :one-one
   "ARROW_EQUILATERAL" :arrow "NONE" nil "ERD_ONE" :one-one "TRIANGLE_FILLED" :fork
   "ERD_ZERO_OR_MORE" :zero-many "ARROW_LINES" :arrow "ROUND" nil "ERD_ZERO_OR_ONE" :zero-one
   "CIRCLE_FILLED" :circle "SQUARE" nil})

(def ^:private magnets
  "Where on a node a connector joins it, as fractions of its size. Original: wEf."
  {"LEFT" [0 0.5] "RIGHT" [1 0.5] "TOP" [0.5 0] "BOTTOM" [0.5 1] "CENTER" [0.5 0.5]})

(defn- shape-kind
  "The kind of shape of node `n`. Original: NDf."
  [{:keys [type shapeWithTextType]}]
  (if (= "SHAPE_WITH_TEXT" type) shapeWithTextType type))

(defn- shape-turn
  "How far further the shape of `kind` is drawn turned. Original: vEf."
  [kind]
  (case kind ("TRIANGLE_DOWN" "TRAPEZOID") 180 ("ENG_QUEUE" "HEXAGON" "OCTAGON") 90 0))

(defn- container? [{:keys [type]}] (contains? #{"SECTION" "FRAME" "GROUP"} type))

(defn- group?
  "Whether node `n` is a group, or a frame that fits what it holds and shows no fill. Original: lCf."
  [{:keys [type resizeToFit] :as n}]
  (or (= "GROUP" type)
      (and (= "FRAME" type) (true? resizeToFit) (not-any? visible? (:fillPaints n)))))

(defn- picture?
  "Whether node `n` has a picture for a fill. Original: nCf."
  [n]
  (some #(and (= "IMAGE" (:type %)) (not= false (:visible %))) (:fillPaints (text/body n))))

(defn- text-object [db file-id]
  (movable-add/new-object db {:type :text} file-id))

(defn- sticky-object [db file-id]
  (-> (simple-note/new-note db file-id {})
      (assoc-in [:data :style :show-author?] false)
      (assoc-in [:data :style :autosize-text?] true)))

(defn- frame-object
  "A frame for node `n`, titled with its name. Original: vEf."
  [db file-id {:keys [type name]}]
  (-> (movable-add/new-unstyled-object db {:type :frame} file-id)
      (update :data #(-> % (dissoc :style)
                         (merge {:frame-type :plain :section (= "SECTION" type) :clip-content false
                                 :style {:color :white :deco :fill}})))
      (assoc-in [:data :content] nil)
      (assoc-in [:data :text] (or name ""))))

(defn- created
  "The object of node `n` before it is placed, nil when it makes none. Original: vEf."
  [db file-id {:keys [type] :as n} shape]
  (cond
    (contains? #{"CONNECTOR" "TABLE" "STAMP" "WIDGET" "CODE_BLOCK" "VECTOR" "HIGHLIGHT"} type) nil
    (picture? n) nil
    (group? n) (build/group-object file-id nil)
    (container? n) (frame-object db file-id n)
    (= "STICKY" type) (sticky-object db file-id)
    (= "TEXT" type) (text-object db file-id)
    (= :annotation shape) nil
    :else (movable-add/new-unstyled-object db {:type :shape :shape-type shape} file-id)))

(defn- with-color [object k] (cond-> object k (assoc-in [:data :style :color] k)))

(defn- colored
  "`object` of node `n` colored by its fill and stroke. Original: RDf."
  [theme object {:keys [type strokeWeight] :as n}]
  (let [body (text/body n)
        connector? (= "CONNECTOR" type)
        fill (first-paint (:fillPaints body))
        stroke (first-paint (:strokePaints body))
        css (css-of (if connector? stroke fill))]
    (case (get-in object [:data :object-type])
      :shape (let [stroke (when (not= 0 (:strokeWeight body)) stroke)
                   {:keys [color deco no-fill?]} (palette/look theme {:fill (css-of fill) :stroke (css-of stroke) :dashed? (boolean (seq (:dashPattern body)))} false)]
               (build/with-look object {:color color :deco deco :no-fill? no-fill?}))
      :frame (with-color object (key-of theme css [:frame-bg :own :tint]))
      :simple-note (with-color object (when (seq css) (:key (palette/sticker-style theme css))))
      (with-color object (key-of theme css [:own])))))

(defn- with-text
  "`object` with the text of node `n`, sized and aligned as it says. Original: ODf."
  [object n]
  (let [type (get-in object [:data :object-type])]
    (if-let [{:keys [blocks font-size align vertical-align]} (when (object-model/supports-text? object)
                                                               (text/read-text n (editor/soft-returns? type)))]
      (let [size (build/font-size-key object font-size)]
        (cond-> (-> object
                    (assoc-in [:data :content] (build/blocks-content blocks type))
                    (assoc-in [:data :style :text-align] align)
                    (assoc-in [:data :style :vertical-align] vertical-align))
          size (text-state/set-font-size size)))
      object)))

(defn- node-object
  "The object of the node of `entry` ({:rect :angle :source}), nil when it makes none. Original: vEf."
  [db file-id theme {:keys [rect angle source]}]
  (let [kind (shape-kind source)
        shape (get shape-types kind :rect)]
    (when-let [o (created db file-id source shape)]
      (let [text? (= "TEXT" (:type source))
            o (build/placed o rect (mod (+ angle (shape-turn kind)) 360))
            o (cond-> o (and text? (= "WIDTH_AND_HEIGHT" (:textAutoResize source))) (assoc-in [:data :autosize] true))
            o (colored theme o source)
            o (with-text o source)]
        o))))

;; ---------------------------------------------------------------------------
;; Rotation

(defn- snapped
  "`entry` with its node turned to the nearest quarter turn, where it is the kind of node that is not
  drawn at any angle. Original: pEf."
  [{:keys [source rect angle world] :as entry}]
  (if (or (container? source)
          (contains? #{"CONNECTOR" "STICKY" "VECTOR" "CODE_BLOCK" "TEXT" "TABLE" "HIGHLIGHT" "STAMP"} (:type source)))
    entry
    (let [{turned :angle turned-rect :rect} (build/quarter-turned entry)
          q (* (/ js/Math.PI 180) (- (* 90 (js/Math.round (/ angle 90))) angle))
          c (js/Math.cos q) s (js/Math.sin q)
          cx (+ (:x rect) (/ (:width rect) 2)) cy (+ (:y rect) (/ (:height rect) 2))]
      (assoc entry :angle turned :rect turned-rect
             :world (model/multiply [c s (- s) c (+ (- cx (* c cx)) (* s cy)) (- cy (* s cx) (* c cy))] world)))))

;; ---------------------------------------------------------------------------
;; Connectors

(defn- end-of
  "{:pos :object} of the end `which` (:start or :end) of the connector of `entry`, joined to what
  `spec` says: where it is on the board and the object it is on, nil when it has no place.
  `entries`: id -> entry, `made`: id -> object. Original: AEf."
  [entry which spec entries made]
  (let [id (model/guid (:endpointNodeID spec))
        id (when-not (= [4294967295 4294967295] id) id)
        target (get entries id)
        object (get made id)
        [rx ry] (or (get magnets (:magnet spec))
                    (when (= "NONE" (:magnet spec))
                      (let [{:keys [x y]} (:relativePosition spec)] (when (and (finite? x) (finite? y)) [x y]))))
        {sx :x sy :y} (get-in target [:source :size])
        pos (cond
              (and target rx) (model/transform-point (:world target) {:x (* sx rx) :y (* sy ry)})
              (nil? id) (model/transform-point (:parent-world entry) (:position spec))
              :else (model/transform-point (:world entry) (get-in entry [:source :figma/connector-geometry which])))]
    (when (model/point? pos)
      (cond-> {:pos pos} object (assoc :object object)))))

(defn- connector-object
  "A connector for the connector node of `entry`, nil when an end has no place. Original: FEf."
  [db vk theme {:keys [source world] :as entry} entries made]
  (let [from (end-of entry :start (:connectorStart source) entries made)
        to (end-of entry :end (:connectorEnd source) entries made)
        points (mapv #(model/transform-point world %) (get-in source [:figma/connector-geometry :points]))]
    (when (and from to (every? model/point? points))
      (-> (connector/make db vk {:type (if (= "ELBOWED" (:connectorLineStyle source)) :elbow :straight)
                                  :from from :to to :points points})
          (assoc-in [:data :from-endpoint] (get endpoints (:connectorStartCap source)))
          (assoc-in [:data :to-endpoint] (get endpoints (:connectorEndCap source)))
          (as-> o (colored theme o source))
          (cond-> (seq (:dashPattern (text/body source))) (assoc-in [:data :style :deco] :dashes))
          (with-text source)))))

;; ---------------------------------------------------------------------------
;; The conversion

(defn- selected-widget?
  "Whether node `id` lies in a widget (a plugin's object), which is not made."
  [by-id widgets id]
  (loop [p (model/parent-guid (get by-id id)) steps 0]
    (cond (nil? p) false
          (contains? widgets p) true
          (>= steps 32) false
          :else (recur (model/parent-guid (get by-id p)) (inc steps)))))

(defn convert
  "The objects of the FigJam nodes read from the clipboard (`read-clip`) for the board of `vk`:
  {:objects [object] :copy-id id}, nil when it holds none that can be made. Original: HEf."
  [db {:keys [file-id] :as vk} {:keys [payload fingerprint]}]
  (try
    (let [{:keys [nodes by-id]} (model/normalize payload)
          theme (flow/sub db :theme.state/theme file-id)
          widgets (set (keep (fn [[id n]] (when (= "WIDGET" (:type n)) id)) by-id))
          nodes (->> nodes
                     (remove #(selected-widget? by-id widgets (:id %)))
                     (mapv snapped))
          entries (into {} (map (juxt :id identity)) nodes)
          made (reduce (fn [m e] (if-let [o (node-object db file-id theme e)] (assoc m (:id e) o) m)) {} nodes)
          made (reduce (fn [m {:keys [id source] :as e}]
                         (if (= "CONNECTOR" (:type source))
                           (if-let [o (connector-object db vk theme e entries m)] (assoc m id o) m)
                           m))
                       made nodes)
          objects (build/nest made (map :id nodes) (fn [id] (:parent (get entries id))))]
      (when (seq objects)
        {:objects objects :copy-id [:figma file-id fingerprint]}))
    (catch :default e
      (if-let [err (read/error-of e)]
        {:error err}
        (do (js/console.warn "Failed to prepare FigJam clipboard" e)
            {:error {:reason :conversion-failed}})))))
