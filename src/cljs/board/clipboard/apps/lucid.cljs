(ns board.clipboard.apps.lucid
  "Pasting what Lucidchart wrote on the clipboard (read by board.clipboard.apps.lucid.read, its nodes
  made by board.clipboard.apps.lucid.model). Blocks are shapes of the kind their class says (a
  rectangle, a decision is a diamond, a terminator a pill, ...), text, sticky notes or frames (the
  containers); lines are connectors between the blocks they join (straight, elbow or through the
  points of a curve); groups are groups. What a block lies in (its group, or the container it is
  within) holds it. Text keeps its bold, italic, strikethrough and links and its lists, and its
  size is the nearest the object has, a shape's made smaller to fit. Colors go to the theme's
  nearest (board.clipboard.apps.palette).
  TODO(port): the kinds of block that need more of the original: tables, cards, timelines,
  legends, notation tables, mockup widgets, icons, emoji, pictures, videos, freehand drawings,
  dividers, code, callouts and braces (they are shapes, or left out), the swimlanes of pools
  and the generated charts (org charts, mind maps, timelines, matrices, container views), which
  are left out.
  Original: LSf with ESf, kSf, $Pf, ySf, tSf, nSf, qSf, MOf, ROf, TOf, FPf, APf, tPf, ORf, ERf, PFf, JOf
  and Hzf (main.js:260100-263615, 469760-469800)."
  (:require [board.clipboard.apps.build :as build]
            [board.clipboard.apps.lucid.model :as model]
            [board.clipboard.apps.lucid.read :as read]
            [board.clipboard.apps.lucid.text :as text]
            [board.clipboard.apps.palette :as palette]
            [board.clipboard.data :as data]
            [board.connector.state.add :as connector-add]
            [board.editor.state :as editor]
            [board.movable.state.add :as movable-add]
            [board.object.render :as render]
            [board.simple-note.state :as simple-note]
            [board.text.layout :as layout]
            [board.text.state :as text-state]
            [clojure.string :as str]
            [editor.core.model.html :as html]
            [geom.rect :as rect]
            [theme.state]
            [uni.flow :as flow]))

(def read-clip
  "What a clipboard ({:text :html}) holds of Lucidchart objects, see board.clipboard.apps.lucid.read."
  read/read-clip)

(def ^:private finite? rect/finite-number?)

;; ---------------------------------------------------------------------------
;; Colors and lines

(defn- color-of
  "{:css :alpha} of a Lucid color: \"#rrggbb\" or \"#rrggbbaa\" (or \"#rgb\"), or the first color of
  a gradient; nil for anything else. Original: QFf."
  [c]
  (cond
    (string? c) (when-let [[_ rgb a] (re-find #"(?i)^#?([0-9a-f]{6})([0-9a-f]{2})?$"
                                              (str/replace (str/trim c) #"(?i)^#?([0-9a-f])([0-9a-f])([0-9a-f])$" "#$1$1$2$2$3$3"))]
                  {:css (str "#" (str/lower-case rgb)) :alpha (if a (/ (js/parseInt a 16) 255) 1)})
    (map? c) (some-> (get-in c [:cs 0 :c]) color-of)))

(defn- visible-color
  "The color unless it is nothing to see. Original: RFf."
  [c]
  (when-let [c (color-of c)] (when (pos? (:alpha c)) c)))

(defn- unset [v] (when-not (or (nil? v) (= "unset" v)) v))

(defn- style-of
  "The fill, line color, line width and stroke style of a block: its own, else its style preset's.
  Original: PFf."
  [elements props]
  (let [preset (some-> (:StylePresetId props) name keyword elements :Properties)]
    {:fill (or (unset (:FillColor props)) (:BlockFillColor preset))
     :line-color (or (unset (:LineColor props)) (:BlockLineColor preset))
     :line-width (or (unset (:LineWidth props)) (:BlockLineWidth preset))
     :stroke-style (or (unset (:StrokeStyle props)) (:BlockStrokeStyle preset))}))

(defn- line-color [{:keys [line-width line-color]}]
  (when-not (and (finite? line-width) (<= line-width 0)) (visible-color line-color)))

(defn- dashed? [{:keys [stroke-style]}] (not (contains? #{nil "unset" "solid"} stroke-style)))

(defn- same-color? [a b] (and a b (= (:css a) (:css b)) (= 1 (:alpha b))))

;; ---------------------------------------------------------------------------
;; Objects

(def ^:private shape-classes
  "The shape and angle of each class of block that has its own. Original: pMf."
  (zipmap (str/split "BPMNDataStore PentagonBlock DecisionBlock UMLEntityBlock BPMNConversation UMLControlBlock UMLHistoryStateBlock UMLUseCaseBlock DataBlock ArchiMate3EventIconBlock UMLFlowFinalBlock UMLEndBlock ArchiMate3ServiceIconBlock ArchiMate3InteractionIconBlock UMLStartBlock ManualOperationBlock ShapePolyStarBlock SummingJunctionBlock DataBlockNew ProcessBlock TerminatorBlockV2 DatabaseBlock TerminatorBlock UMLDecisionBlock RightTriangleBlock ShapeCircleBlock CloudBlock BPMNEvent OctagonBlock ManualOperationBlockNew DirectAccessStorageBlock RectangleBlock HexagonBlock ArchiMate3MaterialIconBlock OrBlock YDMDFDProcessBlock ArchiMate3CollaborationIconBlock PreparationBlock IsoscelesTriangleBlock ArchiMate3SystemSoftwareIconBlock DefaultSquareBlock ConnectorBlock ArchiMate3InterfaceIconBlock BPMNGateway ShapeDiamondBlock UMLBoundaryBlock MergeBlock ArchiMate3RoleIconBlock" #" ")
          [[:cylinder 0] [:hexagon 0] [:diamond 0] [:ellipse 0] [:hexagon 90] [:ellipse 0] [:ellipse 0] [:ellipse 0] [:parallelogram 0] [:pill 0]
           [:ellipse 0] [:ellipse 0] [:pill 0] [:ellipse 0] [:ellipse 0] [:trapezoid 180] [:star 0] [:ellipse 0] [:parallelogram 0] [:rect 0]
           [:pill 0] [:cylinder 0] [:pill 0] [:diamond 0] [:triangle 0] [:ellipse 0] [:cloud 0] [:ellipse 0] [:hexagon 90] [:trapezoid 180]
           [:cylinder 90] [:rect 0] [:hexagon 90] [:hexagon 90] [:ellipse 0] [:ellipse 0] [:ellipse 0] [:hexagon 90] [:triangle 0] [:ellipse 0]
           [:rect 0] [:ellipse 0] [:ellipse 0] [:diamond 0] [:diamond 0] [:ellipse 0] [:triangle 180] [:cylinder 90]]))

(def ^:private brace-classes
  "The classes of notes that are braces, and the property that says which way. Original: qMf."
  {"BraceNoteBlock" :BraceDirection "UI2BraceNoteBlock" :BraceDirection "NoteBlock" :BracketDirection "BPMNTextAnnotation" :BracketDirection})

(def ^:private flipped {:parallelogram :flipped-parallelogram :flipped-parallelogram :parallelogram :left-brace :right-brace :right-brace :left-brace})

(defn- shape-and-angle
  "The shape of block `n` and the angle it is drawn turned by. Original: wMf with tMf."
  [{:keys [class props flip-x? flip-y?]}]
  (let [[shape turn] (cond
                       (contains? shape-classes class) (get shape-classes class)
                       (contains? brace-classes class) [(if (= "Right" (get props (get brace-classes class))) :left-brace :right-brace) 0]
                       (= "FlexiblePolygonBlock" class) (case (if (sequential? (:Vertices props)) (count (:Vertices props)) 0)
                                                          3 [:triangle 0] (5 6 7 8) [:hexagon 0] [:rect 0])
                       (and (string? class) (re-find #"^Venn(?:Plain|Gradient)Color\d+$" class)) [:ellipse 0]
                       :else [:rect 0])]
    (cond
      (contains? #{:flipped-parallelogram :parallelogram} shape) [(if (not= flip-x? flip-y?) (flipped shape) shape) turn]
      (contains? #{:left-brace :right-brace} shape) [(if flip-x? (flipped shape) shape) turn]
      (and flip-y? (contains? #{:trapezoid :triangle :flipped-trapezoid :cylinder} shape)) [shape (mod (+ turn 180) 360)]
      :else [shape turn])))

(defn- quarter-turn [angle] (mod (* 90 (js/Math.round (/ angle 90))) 360))

(defn- turned-rect
  "The rect of `n` with its sides swapped for a quarter turn, rounded to 6 decimals; and the angle as
  a quarter turn. Original: GPf."
  [{:keys [rect angle]}]
  (let [a (quarter-turn (or angle 0))
        {:keys [x y width height]} (if (#{90 270} a)
                                     {:x (+ (:x rect) (/ (- (:width rect) (:height rect)) 2)) :y (+ (:y rect) (/ (- (:height rect) (:width rect)) 2))
                                      :width (:height rect) :height (:width rect)}
                                     rect)
        r6 #(/ (js/Math.round (* % 1e6)) 1e6)]
    {:angle a :rect {:x (r6 x) :y (r6 y) :width (r6 width) :height (r6 height)}}))

(defn- placed
  "`object` in `rect` turned by `angle`, its size its ideal one. Original: K0."
  [object rect angle]
  (-> object
      (update :data dissoc :autosize)
      (assoc-in [:data :rect] (rect/round-out rect))
      (update-in [:data :ideal-size] merge (select-keys rect [:width :height]))
      (assoc-in [:data :angle] angle)))

(defn- text-aligned [{:keys [TextAlign]}] (case TextAlign "left" :left "right" :right :center))

(defn- text-valigned [props]
  (case (or (:TextVAlign props) (:Text_VAlign props)) "top" :top "bottom" :bottom :center))

(def ^:private fit-shapes #{:trapezoid :flipped-trapezoid :diamond})

(defn- available-width
  "How wide the text of shape `object` can be. Original: rPf."
  [object]
  (let [turned (turned-rect {:rect (get-in object [:data :rect]) :angle (get-in object [:data :angle])})
        o (-> object (assoc-in [:data :rect] (:rect turned)))]
    (:width (render/shape-text-box o))))

(defn- fitting-size
  "The largest text size from `size` down that the text of `area` fits `object`'s width in (the
  smallest when it fits in none). Original: tPf."
  [object size plain-text bold?]
  (let [words (remove str/blank? (str/split (or plain-text "") #"\s+"))
        width (available-width object)
        total (when-not (re-find #"[^\x20-\x7E]" (or plain-text "")) (reduce + (map count words)))
        sizes (drop-while #(not= % size) (reverse (text-state/supported-text-sizes object)))
        fits? (fn [s]
                (let [px (build/text-px s)]
                  (or (and total (<= (* total px) width))
                      (every? #(<= (layout/measure % px (when bold? #{:b})) width) words))))]
    (or (first (filter fits? sizes)) (last sizes))))

(defn- blocks-content
  "The content of `blocks` for an object of `type`, the blocks the type has, each with its indent (0
  where it has none)."
  [blocks type]
  (let [content (data/blocks->content (html/restrict blocks {:block-tags (editor/supported-block-tags type)
                                                               :inline-tags (editor/supported-inline-tags type)}))]
    (update-vals content #(update % :indent (fnil identity 0)))))

(defn- with-area
  "`object` with the text of `area` ({:t :m}), sized as it is and aligned as its first line says. Original: APf."
  [object area]
  (let [type (get-in object [:data :object-type])
        soft? (boolean (seq (editor/supported-inline-tags type)))
        {:keys [blocks font-size align]} (text/read-area area soft?)]
    (if-not (seq blocks)
      object
      (let [size (build/font-size-key object (* font-size model/scale))
            shape-type (get-in object [:data :shape-type])
            size (when size
                   (if (or (not= :shape type) (contains? #{:left-brace :right-brace} shape-type))
                     size
                     (fitting-size object (if (contains? fit-shapes shape-type) (text-state/next-text-size object true size) size)
                                   (text/plain area) (boolean (some #(some (fn [l] (some #{:b} (:marks l))) (:leaves %)) blocks)))))]
        (cond-> (assoc-in object [:data :content] (blocks-content blocks type))
          align (assoc-in [:data :style :text-align] align)
          size (text-state/set-font-size size))))))

(defn- with-text
  "`object` with the text of `props` and its alignment. Original: FPf."
  [object props]
  (-> object
      (assoc-in [:data :style :text-align] (text-aligned props))
      (assoc-in [:data :style :vertical-align] (text-valigned props))
      (with-area (text/text-area props))))

(defn- fill-and-line
  "`object` colored for the fill and line of `style` (its deco filled, outlined or dashed). Original: MOf."
  [theme object style]
  (let [fill (visible-color (:fill style))
        line (line-color style)
        line (if (same-color? line fill) nil line)
        {:keys [color deco no-fill?]} (palette/look theme {:fill (:css fill) :stroke (:css line) :dashed? (dashed? style)} false)]
    (cond-> (assoc-in object [:data :style :deco] deco)
      color (assoc-in [:data :style :color] color)
      no-fill? (assoc-in [:data :style :no-fill?] true)
      (not no-fill?) (update-in [:data :style] dissoc :no-fill?)
      (and no-fill? (= :fill deco)) (assoc-in [:data :style :deco] :outline))))

(defn- outline-only
  "`object` colored for the line of `style` and drawn outlined or dashed with no fill. Original: ROf."
  [theme object style]
  (let [line (line-color style)
        color (when line (:key (palette/match theme (:css line) (:stroke palette/roles))))]
    (cond-> (assoc-in object [:data :style :deco] (if (dashed? style) :dashes :outline))
      color (assoc-in [:data :style :color] color)
      true (assoc-in [:data :style :no-fill?] true))))

(defn- shape-object
  "A shape for block `n`. Original: $Pf."
  [db file-id theme elements n]
  (let [[shape turn] (shape-and-angle n)
        {:keys [angle rect]} (turned-rect n)
        style (style-of elements (:props n))
        o (-> (movable-add/new-unstyled-object db {:type :shape :shape-type shape} file-id)
              (update :data dissoc :ideal-size)
              (placed rect (mod (+ angle turn) 360)))
        o (if (contains? #{:left-brace :right-brace} shape)
            (outline-only theme o style)
            (fill-and-line theme o style))]
    {:object (with-text o (:props n)) :angle angle}))

(defn- text-object [db file-id n]
  (when (text/text-area (:props n))
    {:object (-> (movable-add/new-object db {:type :text} file-id)
                 (placed (:rect n) 0)
                 (cond-> (false? (get-in n [:props :FixedWidth])) (assoc-in [:data :autosize] true))
                 (with-text (:props n)))
     :angle 0}))

(defn- sticky-object [db file-id theme elements n]
  (let [style (style-of elements (:props n))
        fill (some-> (visible-color (:fill style)) :css)
        color (when fill (:key (palette/sticker-style theme fill)))
        o (-> (simple-note/new-note db file-id {})
              (assoc-in [:data :style :show-author?] false)
              (placed (:rect n) 0)
              (cond-> color (assoc-in [:data :style :color] color))
              (with-text (:props n)))]
    {:object (assoc-in o [:data :style :autosize-text?] (some? (get-in n [:props :DynamicFontSize]))) :angle 0}))

(defn- frame-style
  "The color and deco of the frame for a container of `style`: its fill's nearest when it has one that
  isn't white, else an outline in its line's. Original: ERf."
  [theme style]
  (let [fill (when-let [css (:css (visible-color (:fill style)))] (:key (palette/match theme css [:frame-bg :own :tint])))
        line (when-let [css (:css (line-color style))] (:key (palette/match theme css [:own])))]
    (if (and fill (not= :white fill))
      {:color fill :deco :fill}
      {:color (or line :light-gray) :deco :outline})))

(defn- container-object
  "A frame for container block `n`, titled with its text. Original: ORf with DRf."
  [db file-id theme elements n title]
  {:object (-> (movable-add/new-unstyled-object db {:type :frame} file-id)
               (update :data #(-> % (dissoc :style) (merge {:frame-type :plain :section true :clip-content false :style (frame-style theme (style-of elements (:props n)))})))
               (placed (:rect n) 0)
               (assoc-in [:data :content] nil)
               (assoc-in [:data :text] (or title "")))
   :angle 0})

(defn- rotated-point
  "Where (`kx`, `ky`) of the rect of block `n` lies, as fractions of its size, turned by its angle about
  its center. Original: IPf."
  [{:keys [rect angle]} kx ky]
  (let [{:keys [x y width height]} rect
        cx (+ x (/ width 2)) cy (+ y (/ height 2))
        dx (* (- kx 0.5) width) dy (* (- ky 0.5) height)
        a (* (/ js/Math.PI 180) angle)]
    {:x (+ cx (- (* dx (js/Math.cos a)) (* dy (js/Math.sin a))))
     :y (+ cy (* dx (js/Math.sin a)) (* dy (js/Math.cos a)))}))

(defn- brace-object
  "One of the two braces of a bracket: a left brace at its side, at its angle (the other side's turned
  half way round), drawn with its line. Original: zRf."
  [db file-id theme elements n]
  (let [{:keys [angle]} (turned-rect n)
        {:keys [rect side props]} n
        style (style-of elements props)
        thick (min 16 (/ (:height rect) 8))
        wide (* thick (if (contains? #{0 180} angle) 4 8))
        shift (* (if (zero? side) -1 1) (- (/ wide 2) (* 2 thick)))
        a (* (/ js/Math.PI 180) angle)
        p (rotated-point (assoc n :angle angle) side 0.5)
        cx (+ (:x p) (* shift (js/Math.cos a)))
        cy (+ (:y p) (* shift (js/Math.sin a)))
        box {:x (- cx (/ wide 2)) :y (- cy (/ (:height rect) 2)) :width wide :height (:height rect)}
        {:keys [rect]} (turned-rect {:rect box :angle angle})]
    {:object (-> (movable-add/new-unstyled-object db {:type :shape :shape-type :left-brace} file-id)
                 (update :data dissoc :ideal-size)
                 (placed rect (mod (+ angle (* 180 side)) 360))
                 (as-> o (outline-only theme o style)))
     :angle nil}))

(defn- caption-object
  "The title of a bracket, a text above it. Original: ARf."
  [db file-id n]
  {:object (-> (movable-add/new-object db {:type :text} file-id)
               (placed (assoc (:rect n) :y (- (get-in n [:rect :y]) 28) :height 28) 0)
               (assoc-in [:data :autosize] true)
               (assoc-in [:data :style :text-align] :left)
               (with-area (get-in n [:props :Text])))
   :angle nil})

(defn- block-kind
  "What kind of object block `n` makes, nil for none. Original: oMf."
  [{:keys [class props] :as n}]
  (cond
    (contains? #{"HotspotBlock" "ActionBlock"} class) nil
    (contains? #{"UMLTextBlock" "TextBlock" "DefaultTextBlock" "DefaultTextBlockNew" "AutoGrowTextBlock"} class) :text
    (contains? #{"StickiesStickyNoteBlock" "StickyNoteBlock" "DefaultStickyNoteBlock"} class) :sticky
    (model/pool? n) :pool
    (contains? #{"BracketBlock" "BraceBlock"} class) nil
    (true? (:Magnetize props)) :container
    :else :shape))

(defn- block-object
  "The {:object :angle} of block `n`, nil when it makes none. Original: kSf."
  [db file-id theme elements n]
  (case (block-kind n)
    :text (text-object db file-id n)
    :sticky (sticky-object db file-id theme elements n)
    :shape (shape-object db file-id theme elements n)
    :container (container-object db file-id theme elements n
                                 (some (fn [k] (text/plain (get (:props n) k))) [:FrameTitle :FloatingTitle :Title :Text]))
    :pool (let [style (style-of elements (:props n))
                title (some (fn [k] (text/plain (get (:props n) k))) [:FloatingTitle :poolPrimaryTitleKey])]
            (when (or title (= :fill (:deco (frame-style theme style))))
              (container-object db file-id theme elements n title)))
    nil))

;; ---------------------------------------------------------------------------
;; Lines

(def ^:private endpoints
  "The endpoint each of Lucid's arrow styles is. Original: sSf."
  (zipmap (str/split "Asynch2;CFN ERD One Or More Arrow;Big Open Arrow;Asynch1;Composition;Open Arrow;BPMN Conditional;CFN ERD Exactly One Arrow;CircleOpen;None;Hollow Arrow;Arrow;Nesting;CFN ERD Zero Or More Arrow;CFN ERD Zero Or One Arrow;CFN ERD Many Arrow;Aggregation;CircleClosed;Generalization;CFN ERD One Arrow;Equilateral Arrow;Equilateral Hollow Arrow" #";")
          [:arrow :one-many :arrow :arrow :diamond :arrow :diamond :one-one :circle nil :arrow :arrow :circle :zero-many :zero-one :one-many :diamond :circle :arrow :one-one :arrow :arrow]))

(defn- line-end
  "{:pos :object} of the end `ep` of a line: where it is on the block it is joined to, else where it is
  on the board. `nodes`: id -> node, `made`: id -> {:object :angle}. Original: nSf."
  [ep nodes made]
  (let [id (:Block ep) n (get nodes id) m (get made id)
        kx (:LinkX ep) ky (:LinkY ep)
        joined? (boolean (and n m (finite? (:angle m)) (finite? kx) (finite? ky)))
        o (:object m)
        pos (if-not joined?
              (model/point ep)
              (if (zero? (:angle m))
                (let [{:keys [x y width height]} (get-in o [:data :rect])] {:x (+ x (* kx width)) :y (+ y (* ky height))})
                (rotated-point (assoc n :angle (:angle m)) kx ky)))]
    (when (and pos (finite? (:x pos)) (finite? (:y pos)))
      (cond-> {:pos pos} joined? (assoc :object o)))))

(defn- label-text
  "{:blocks :anchor} of the text areas of a line: what they say, one after the other by where on the
  line they are (the first's place is the label's). Original: pSf with qSf."
  [props]
  (let [areas (->> (:TextAreas props) vals
                   (filter #(and (map? %) (map? (:Value %))))
                   (sort-by #(if (finite? (:Location %)) (:Location %) 0.5)))
        blocks (mapcat (fn [a] (:blocks (text/read-area (:Value a) true))) areas)]
    (when (seq blocks)
      {:blocks (vec blocks)
       :anchor (let [l (:Location (first areas))] (when (finite? l) (max 0 (min 1 l))))})))

(defn- connector
  "A connector from end `from` to end `to`, through `points`, drawn as line `props` says. Original: tSf."
  [db vk theme props from to points]
  (let [c (connector-add/preview db vk {:id (random-uuid)
                                        :connector-type (if (= "elbow" (:Shape props)) :elbow :straight)
                                        :from (connector-add/end (:pos from) (:object from))
                                        :to (connector-add/end (:pos to) (:object to))})
        color (let [lc (:LineColor props)
                    css (if (contains? #{nil "unset"} lc) "#3a414a" (:css (color-of lc)))]
                (when css (:key (palette/match theme css [:own]))))]
    (cond-> (-> c
                (update :data dissoc :text-anchor)
                (assoc-in [:data :from-endpoint] (get endpoints (get-in props [:Endpoint1 :Style])))
                (assoc-in [:data :to-endpoint] (get endpoints (get-in props [:Endpoint2 :Style])))
                (assoc-in [:data :rect] (build/points-rect (concat [(:pos from) (:pos to)] points))))
      (seq points) (assoc-in [:data :points] (vec points))
      color (assoc-in [:data :style :color] color)
      (dashed? {:stroke-style (:StrokeStyle props)}) (assoc-in [:data :style :deco] :dashes))))

(defn- control-point
  "A point off the middle of the line from `a` to `b`, to bend a cyclical line through. Original: uSf."
  [a b]
  {:x (+ (/ (+ (:x a) (:x b)) 2) (* 0.2 (- (:y b) (:y a)))) :y (- (/ (+ (:y a) (:y b)) 2) (* 0.2 (- (:x b) (:x a))))})

(defn- with-label [object props]
  (if-let [{:keys [blocks anchor]} (label-text props)]
    (let [content (blocks-content blocks :connector)]
      (cond-> (assoc-in object [:data :content] content)
        anchor (assoc-in [:data :text-anchor] {:rel anchor})))
    object))

(defn- line-objects
  "The connectors of line `n` (two for a cyclical one), nil when an end has no place. Original: ySf."
  [db vk theme nodes made n]
  (let [props (:props n)
        from (line-end (:Endpoint1 props) nodes made)
        to (line-end (:Endpoint2 props) nodes made)
        bends (when (= "curve" (:Shape props))
                (seq (keep #(some-> (:p %) model/point) (when (sequential? (:BezierJoints props)) (:BezierJoints props)))))]
    (when (and from to)
      (if (= "cyclical" (:Shape props))
        [(with-label (connector db vk theme props from to [(control-point (:pos from) (:pos to))]) props)
         (connector db vk theme props to from [(control-point (:pos to) (:pos from))])]
        [(with-label (connector db vk theme props from to bends) props)]))))

;; ---------------------------------------------------------------------------
;; The conversion

(defn convert
  "The objects of the Lucidchart objects read from the clipboard (`read-clip`) for the board of `vk`:
  {:objects [object] :copy-id id}, nil when it holds none that can be made. Original: ESf."
  [db {:keys [file-id] :as vk} {:keys [content]}]
  (try
    (let [{:keys [nodes by-id elements]} (model/normalize (read/parse content))
          theme (flow/sub db :theme.state/theme file-id)
          made (reduce (fn [made n]
                         (let [m (case (:kind n)
                                   :block (block-object db file-id theme elements n)
                                   :brace (brace-object db file-id theme elements n)
                                   :caption (caption-object db file-id n)
                                   :group {:object (build/group-object file-id nil) :angle 0}
                                   :activity nil
                                   nil)]
                           (cond-> made m (assoc (:id n) m))))
                       {} nodes)
          lines (reduce (fn [acc n]
                          (if (= :line (:kind n))
                            (if-let [[a b] (line-objects db vk theme by-id made n)]
                              (cond-> (assoc acc (:id n) a) b (assoc (str (:id n) "/back") b))
                              acc)
                            acc))
                        {} nodes)
          objects (merge (into {} (map (fn [[id m]] [id (:object m)])) made) lines)
          ;; The nearest ancestor that has an object.
          owner (fn [id] (loop [p (:parent (get by-id id))]
                           (cond (nil? p) nil (contains? objects p) p :else (recur (:parent (get by-id p))))))
          held (set (keep owner (keys objects)))
          ;; A group is as big as what it holds, and a group that holds nothing is not made.
          grouped (reduce (fn [objs id]
                            (let [kids (filter #(= id (owner %)) (keys objs))
                                  rects (keep #(get-in objs [% :data :rect]) kids)]
                              (if (and (= :group (get-in objs [id :data :object-type])) (not (contains? held id)))
                                objs
                                (cond-> objs
                                  (= :group (get-in objs [id :data :object-type])) (assoc-in [id :data :rect] (rect/bounding-rect rects))))))
                          objects (reverse (map :id (filter #(= :group (:kind %)) nodes))))
          result (vec (keep (fn [n]
                              (let [id (:id n)]
                                (concat (when-let [o (get grouped id)]
                                          (when-not (and (= :group (get-in o [:data :object-type])) (not (contains? held id)))
                                            [(cond-> o (owner id) (assoc-in [:data :parent-object-id] (:item-id (get grouped (owner id)))))]))
                                        (when-let [o (get grouped (str id "/back"))]
                                          [(cond-> o (owner id) (assoc-in [:data :parent-object-id] (:item-id (get grouped (owner id)))))]))))
                            nodes))]
      (when-let [objs (seq (apply concat result))]
        {:objects (vec objs) :copy-id [:lucid file-id (hash content)]}))
    (catch :default e
      (if-let [err (read/error-of e)]
        {:error err}
        (do (js/console.warn "Failed to prepare Lucid clipboard" e)
            {:error {:reason :conversion-failed}})))))
