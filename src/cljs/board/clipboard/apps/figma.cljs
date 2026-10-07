(ns board.clipboard.apps.figma
  "Pasting what FigJam wrote on the clipboard (read by board.clipboard.apps.figma.read, its nodes put in
  order by board.clipboard.apps.figma.model and given what they are by board.clipboard.apps.figma.prepare).
  Sticky notes are sticky notes, shapes with text are shapes of the kind they are (a hexagon, a cylinder, a
  pill, ...; a speech bubble an annotation), text is text, sections and frames are frames and groups are
  groups; connectors join the objects they were drawn between (straight, elbow or through the points of a
  curve). What lies in a section, frame or group is placed in it. Text keeps its bold, italic,
  strikethrough and links, its headings and lists, and its size is the nearest the object has. Colors go
  to the theme's nearest (board.clipboard.apps.palette). A shape turned off the quarter turns is drawn
  straight, in the place it takes. Tables are tables (a column as wide as it says, a cell with its text,
  alignment and fill), code blocks code in their language, pen and highlighter drawings strokes along
  their lines, link and embed widgets links, stamps and the components that are shapes (a database, a
  server, ...) icons, or the emoji or words they say, and the text of a tree a mind map. What the original
  leaves out is left out: pictures, widgets of other plugins, drawings that are not a pen's.
  Original: HEf with vEf, FEf, AEf, RDf, pEf, ODf, QDf, oEf, tEf, qEf and rDf (main.js:258968-259750,
  469757-469760)."
  (:require [board.clipboard.apps.annotation :as annotation]
            [board.clipboard.apps.build :as build]
            [board.clipboard.apps.connector :as connector]
            [board.clipboard.apps.figma.kiwi :as kiwi]
            [board.clipboard.apps.figma.model :as model]
            [board.clipboard.apps.figma.prepare :as prepare]
            [board.clipboard.apps.figma.read :as read]
            [board.clipboard.apps.figma.text :as text]
            [board.clipboard.apps.objects :as objects]
            [board.clipboard.apps.palette :as palette]
            [board.clipboard.apps.table :as table]
            [board.editor.state :as editor]
            [board.freehand.model :as freehand]
            [board.mindmap.state :as mindmap]
            [board.movable.state.add :as movable-add]
            [board.object.model :as object-model]
            [board.simple-note.state :as simple-note]
            [board.text.state :as text-state]
            [clojure.string :as str]
            [geom.paper :as paper]
            [geom.rect :as rect]
            [icon.state]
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

(defn- decoded
  "The text `s` as its percent-encoding says, itself where that is not valid. Original: mDf."
  [s]
  (when (string? s)
    (when (> (count s) 100000) (kiwi/reject! :too-large))
    (try (js/decodeURIComponent s) (catch :default _ s))))

(defn- link-of
  "{:url :title} of the link or embed widget node `n` says, nil for any other node or an address that is
  not http. Original: rDf."
  [{:keys [type widgetMetadata linkPreviewData embedData]}]
  (when (= "WIDGET" type)
    (when-let [{:keys [url title]} (case (:pluginID widgetMetadata)
                                     "LINK_PREVIEW_WIDGET" linkPreviewData
                                     "EMBED_WIDGET" embedData
                                     nil)]
      (let [shown (decoded url)
            url (if (and (string? url) (build/http-url? url)) url shown)
            title (decoded title)]
        (when (build/http-url? url)
          {:url url :title (if (str/blank? title) url title)})))))

(defn- code-object [db file-id n]
  (let [chars (get-in (text/part n 1) [:textData :characters])
        chars (if (string? chars) chars "")]
    (when (> (count chars) 100000) (kiwi/reject! :too-large))
    (objects/code-object db file-id chars (build/code-syntax (:codeBlockLanguage n)))))

(defn- mindmap-object
  "A mind map node of the level (and side of its root) `info` says. Original: vEf."
  [db file-id {:keys [level side]}]
  (-> (movable-add/new-unstyled-object db {:type :mindmap} file-id)
      (update :data merge {:content (movable-add/block) :level level :is-root? (zero? level)
                           :inherited-style {:layout :horizontal :lines :curvy :deco :outline}})
      (update :data dissoc :url)
      (cond-> side (assoc-in [:data :inherited-style :side] side))))

(defn- icon-object
  "The icon `icon-name`, silver, filled unless `deco` says. Original: vEf."
  [db file-id icon-name deco]
  (-> (movable-add/new-unstyled-object db {:type :icon} file-id)
      (assoc-in [:data :icon-name] icon-name)
      (assoc-in [:data :content] (movable-add/block))
      (assoc-in [:data :style] {:color :silver :deco (or deco :fill)})))

(defn- created
  "The object of `entry` before it is placed, nil when it makes none. Original: vEf."
  [db file-id {:keys [source mindmap icon-name icon-deco]} shape]
  (let [type (:type source)]
    (cond
      (contains? #{"CONNECTOR" "TABLE" "VECTOR" "HIGHLIGHT"} type) nil
      (= "WIDGET" type) (when-let [{:keys [url title]} (link-of source)] (build/link-object file-id url title))
      mindmap (mindmap-object db file-id mindmap)
      icon-name (icon-object db file-id icon-name icon-deco)
      (= "STAMP" type) nil
      (picture? source) nil
      (= "CODE_BLOCK" type) (code-object db file-id source)
      (group? source) (build/group-object file-id nil)
      (container? source) (frame-object db file-id source)
      (= "STICKY" type) (sticky-object db file-id)
      (= "TEXT" type) (text-object db file-id)
      (= :annotation shape) (annotation/make db file-id)
      :else (movable-add/new-unstyled-object db {:type :shape :shape-type shape} file-id))))

(defn- with-color [object k] (cond-> object k (assoc-in [:data :style :color] k)))

(defn- colored
  "`object` of node `n` colored by its fill and stroke. Original: RDf."
  [theme object {:keys [type strokeWeight] :as n}]
  (let [body (text/body n)
        connector? (or (= "CONNECTOR" type) (= :freehand (get-in object [:data :object-type])))
        fill (first-paint (:fillPaints body))
        stroke (first-paint (:strokePaints body))
        css (css-of (if connector? stroke fill))]
    (case (get-in object [:data :object-type])
      (:shape :w-annotation) (let [stroke (when (not= 0 (:strokeWeight body)) stroke)
                   {:keys [color deco no-fill?]} (palette/look theme {:fill (css-of fill) :stroke (css-of stroke) :dashed? (boolean (seq (:dashPattern body)))} false)]
               (build/with-look object {:color color :deco deco :no-fill? no-fill?}))
      :icon (let [stroke (when (not= 0 (:strokeWeight body)) stroke)
                  color (if (or fill stroke) (key-of theme (css-of (or stroke fill)) [:own]) :white)]
              (cond-> (assoc-in object [:data :style :deco] (if stroke :outline :fill))
                color (assoc-in [:data :style :color] color)))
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

(defn- stroke-object
  "The pen or highlighter stroke of the drawing node of `entry`, nil when it has no line it can draw.
  Original: qEf, xzf and the rect of vEf."
  [file-id {:keys [source world]}]
  (when-let [segments (get-in source [:figma/freehand-geometry :segments])]
    (let [linear (assoc world 4 0 5 0)
          moved (mapv (fn [{:keys [point handle-in handle-out]}]
                        {:point (model/transform-point world point)
                         :in (model/transform-point linear handle-in)
                         :out (model/transform-point linear handle-out)})
                      segments)
          plus (fn [a b] (when (and a b) {:x (+ (:x a) (:x b)) :y (+ (:y a) (:y b))}))]
      (when (every? (fn [{:keys [point in out]}] (every? model/point? [point in out (plus point in) (plus point out)])) moved)
        (let [highlight? (= "HIGHLIGHT" (:type source))
              style (build/pen-style (:strokeWeight source) highlight?)
              path (paper/path (mapv (fn [{:keys [point in out]}] [[(:x point) (:y point)] [(:x in) (:y in)] [(:x out) (:y out)]]) moved) false)
              {:keys [x y width height]} (freehand/bounds (paper/segments-of path))
              half (/ (freehand/stroke-width style) 2)
              rect {:x (- x half) :y (- y half) :width (+ width (* 2 half)) :height (+ height (* 2 half))}]
          (build/placed (build/pen-object file-id path style rect) rect 0))))))

(defn- node-object
  "The object of `entry`, nil when it makes none. Original: vEf."
  [db file-id theme {:keys [rect angle source mindmap icon-deco stamp-style] :as entry}]
  (if (contains? #{"VECTOR" "HIGHLIGHT"} (:type source))
    (when-let [o (stroke-object file-id entry)] (colored theme o source))
    (let [kind (shape-kind source)
          shape (get shape-types kind :rect)]
      (when-let [o (created db file-id entry shape)]
        (let [type (get-in o [:data :object-type])
              text? (= "TEXT" (:type source))
              ;; A mind map's nodes all start where its root does (the layout then spreads them out).
              o (build/placed o (cond-> rect mindmap (merge (:anchor mindmap))) (mod (+ angle (shape-turn kind)) 360))
              o (cond-> o (or mindmap (and text? (= "WIDTH_AND_HEIGHT" (:textAutoResize source)))) (assoc-in [:data :autosize] true))
              o (if (or (= :code type) icon-deco) o (colored theme o source))
              o (cond-> o stamp-style (-> (assoc-in [:data :style :color] (:color stamp-style))
                                          (assoc-in [:data :style :deco] (:deco stamp-style))
                                          (update-in [:data :style] dissoc :no-fill?)))
              o (if (= :code type) o (with-text o source))]
          (if (= :w-annotation type)
            (-> o
                (assoc-in [:data :style :show-author?] false)
                (cond-> (= :dashes (get-in o [:data :style :deco])) (assoc-in [:data :style :deco] :outline))
                (annotation/pointing (annotation/default-arrow (get-in o [:data :rect]))))
            o))))))

;; ---------------------------------------------------------------------------
;; Tables

(defn- positions
  "The guids of the rows or columns (`k`) of table node `n`, in the order of their positions, nil when it
  has none, too many or ones that are not usable. Original: VDf."
  [n k]
  (let [entries (get-in n [k :entries])
        ids (mapv #(model/guid (:id %)) entries)]
    (when (and (seq entries) (<= (count entries) 2000) (every? some? ids) (= (count ids) (count (set ids)))
               (every? #(string? (:position %)) entries))
      (mapv #(model/guid (:id %)) (sort-by :position entries)))))

(defn- cell-part
  "What node `v` (overrides by their guid paths) says of the cell of `row` and `col`: the part `k` (0 its
  fill, 1 its text) laid over what is said for all. Original: WDf."
  [v k row col]
  (merge (get v [[4e7 (+ k 2)]]) (get v [[4e7 k] row col])))

(defn- table-entry
  "{:object :items} of the table of `entry`, nil when it has no rows or columns it can make a table of.
  Original: oEf."
  [db file-id theme {:keys [rect source]}]
  (let [rows (positions source :tableRowPositions)
        cols (positions source :tableColumnPositions)]
    (when (and rows cols (<= (* (count rows) (count cols)) 2000))
      (let [sizes (into {} (map (fn [e] [(model/guid (:id e)) (:size e)])) (get-in source [:tableColumnWidths :entries]))
            widths (mapv #(get sizes % (/ (get-in source [:size :x]) (count cols))) cols)]
        (when (every? #(and (finite? %) (< 0 % 1e6)) widths)
          (let [v (into {} (map (fn [o] [(mapv model/guid (get-in o [:guidPath :guids])) o]))
                        (get-in source [:nodeGenerationData :overrides]))
                parts (fn [k row col] (cell-part v k row col))]
            (when (> (reduce + (for [row rows col cols] (count (str (get-in (parts 1 row col) [:textData :characters]))))) 100000)
              (kiwi/reject! :too-large))
            (let [{:keys [object items]}
                  (table/make db file-id rect (table/widths (:width rect) widths)
                              {:head-style {:deco :hide :color :white} :table-style {:deco :outline}}
                              rows
                              (fn [row _ _ ci _]
                                (let [col (nth cols ci)
                                      {:keys [blocks align]} (text/read-text (parts 1 row col) true)
                                      fill (css-of (first-paint (:fillPaints (parts 0 row col))))
                                      color (when (seq fill) (:key (palette/match theme fill [:own :tint])))]
                                  (cond-> {}
                                    (seq blocks) (assoc :blocks (build/cell-content blocks))
                                    align (assoc :text-align align)
                                    color (assoc :color color :deco :fill)))))
                  size (build/font-size-key object (:fontSize (get v [[4e7 3]])))]
              {:object (cond-> object size (text-state/set-font-size size)) :items items})))))))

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
      ;; Where it joins a mind map node is told by the rect the node had, not where the map starts.
      (cond-> {:pos pos} object (assoc :object (cond-> object (:mindmap target) (assoc-in [:data :rect] (:rect target))))))))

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

(defn- inherit-styles
  "`objects` with the mind map nodes in them having the style the nodes above them pass down, from the
  roots down. Original: what a pasted mind map's nodes are given when they are added."
  [objects]
  (let [mind? #(= :mindmap (get-in % [:data :object-type]))
        by-id (volatile! (into {} (map (juxt :item-id identity)) objects))
        done (volatile! #{})
        settle (fn settle [o]
                 (let [id (:item-id o)]
                   (if (or (contains? @done id) (not (mind? o)) (zero? (get-in o [:data :level] 0)))
                     (get @by-id id)
                     (let [parent (some-> (get-in o [:data :parent-object-id]) (@by-id) settle)
                           o' (if (and parent (mind? parent)) (mindmap/inherit-from parent (get @by-id id)) (get @by-id id))]
                       (vswap! by-id assoc id o')
                       (vswap! done conj id)
                       o'))))]
    (mapv settle objects)))

(defn convert
  "The objects of the FigJam nodes read from the clipboard (`read-clip`) for the board of `vk`:
  {:objects [object] :copy-id id}, nil when it holds none that can be made. Original: HEf."
  [db {:keys [file-id] :as vk} {:keys [payload fingerprint]}]
  (try
    (let [{:keys [nodes by-id children]} (model/normalize payload)
          theme (flow/sub db :theme.state/theme file-id)
          icons (flow/sub db :icon.state/icons)
          widgets (set (keep (fn [[id n]] (when (= "WIDGET" (:type n)) id)) by-id))
          nodes (->> nodes
                     (prepare/shape-icons by-id children #(contains? icons (keyword %)))
                     (prepare/stamps by-id)
                     (remove #(selected-widget? by-id widgets (:id %)))
                     prepare/mind-maps
                     (mapv snapped))
          entries (into {} (map (juxt :id identity)) nodes)
          tables (into {} (keep (fn [e] (when (= "TABLE" (:type (:source e)))
                                          (when-let [t (table-entry db file-id theme e)] [(:id e) t]))))
                       nodes)
          made (reduce (fn [m e] (if-let [o (node-object db file-id theme e)] (assoc m (:id e) o) m)) {} nodes)
          made (into made (map (fn [[id t]] [id (:object t)])) tables)
          made (reduce (fn [m {:keys [id source] :as e}]
                         (if (= "CONNECTOR" (:type source))
                           (if-let [o (connector-object db vk theme e entries m)] (assoc m id o) m)
                           m))
                       made nodes)
          objects (inherit-styles (build/nest made (map :id nodes) (fn [id] (:parent (get entries id)))))
          table-items (vec (mapcat (fn [{:keys [id]}] (:items (get tables id))) nodes))]
      (when (seq objects)
        (cond-> {:objects objects :copy-id [:figma file-id fingerprint]}
          (seq table-items) (assoc :table-items table-items))))
    (catch :default e
      (if-let [err (read/error-of e)]
        {:error err}
        (do (js/console.warn "Failed to prepare FigJam clipboard" e)
            {:error {:reason :conversion-failed}})))))
