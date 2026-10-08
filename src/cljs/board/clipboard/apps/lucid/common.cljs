(ns board.clipboard.apps.lucid.common
  "What the converters of Lucidchart's blocks have in common: the colors and lines of a block's style, the
  shape and angle its class says, the text it is given and the shape, text, sticky note, frame and brace
  objects made of blocks. Original: PFf, pMf, wMf, tMf, rPf, tPf, APf, FPf, MOf, ROf, $Pf, ERf, ORf, zRf,
  ARf and their helpers (main.js:260100-263206)."
  (:require [board.clipboard.apps.build :as build]
            [board.clipboard.apps.lucid.geometry :as geometry]
            [board.clipboard.apps.lucid.text :as text]
            [board.clipboard.apps.palette :as palette]
            [board.editor.state :as editor]
            [board.movable.state.add :as movable-add]
            [board.object.render :as render]
            [board.simple-note.state :as simple-note]
            [board.text.layout :as layout]
            [board.text.state :as text-state]
            [clojure.string :as str]
            [geom.rect :as rect]))

(def finite? rect/finite-number?)

;; ---------------------------------------------------------------------------
;; Colors and lines

(defn color-of
  "{:css :alpha} of a Lucid color: \"#rrggbb\" or \"#rrggbbaa\" (or \"#rgb\"), or the first color of
  a gradient; nil for anything else. Original: QFf."
  [c]
  (cond
    (string? c) (when-let [[_ rgb a] (re-find #"(?i)^#?([0-9a-f]{6})([0-9a-f]{2})?$"
                                              (str/replace (str/trim c) #"(?i)^#?([0-9a-f])([0-9a-f])([0-9a-f])$" "#$1$1$2$2$3$3"))]
                  {:css (str "#" (str/lower-case rgb)) :alpha (if a (/ (js/parseInt a 16) 255) 1)})
    (map? c) (some-> (get-in c [:cs 0 :c]) color-of)))

(defn visible-color
  "The color unless it is nothing to see. Original: RFf."
  [c]
  (when-let [c (color-of c)] (when (pos? (:alpha c)) c)))

(defn unset [v] (when-not (or (nil? v) (= "unset" v)) v))

(defn style-of
  "The fill, line color, line width and stroke style of a block: its own, else its style preset's.
  Original: PFf."
  [elements props]
  (let [preset (some-> (:StylePresetId props) name keyword elements :Properties)]
    {:fill (or (unset (:FillColor props)) (:BlockFillColor preset))
     :line-color (or (unset (:LineColor props)) (:BlockLineColor preset))
     :line-width (or (unset (:LineWidth props)) (:BlockLineWidth preset))
     :stroke-style (or (unset (:StrokeStyle props)) (:BlockStrokeStyle preset))}))

(defn line-color [{:keys [line-width line-color]}]
  (when-not (and (finite? line-width) (<= line-width 0)) (visible-color line-color)))

(defn dashed? [{:keys [stroke-style]}] (not (contains? #{nil "unset" "solid"} stroke-style)))

(defn same-color? [a b] (and a b (= (:css a) (:css b)) (= 1 (:alpha b))))

;; ---------------------------------------------------------------------------
;; Objects

(def shape-classes
  "The shape and angle of each class of block that has its own. Original: pMf."
  (zipmap (str/split "BPMNDataStore PentagonBlock DecisionBlock UMLEntityBlock BPMNConversation UMLControlBlock UMLHistoryStateBlock UMLUseCaseBlock DataBlock ArchiMate3EventIconBlock UMLFlowFinalBlock UMLEndBlock ArchiMate3ServiceIconBlock ArchiMate3InteractionIconBlock UMLStartBlock ManualOperationBlock ShapePolyStarBlock SummingJunctionBlock DataBlockNew ProcessBlock TerminatorBlockV2 DatabaseBlock TerminatorBlock UMLDecisionBlock RightTriangleBlock ShapeCircleBlock CloudBlock BPMNEvent OctagonBlock ManualOperationBlockNew DirectAccessStorageBlock RectangleBlock HexagonBlock ArchiMate3MaterialIconBlock OrBlock YDMDFDProcessBlock ArchiMate3CollaborationIconBlock PreparationBlock IsoscelesTriangleBlock ArchiMate3SystemSoftwareIconBlock DefaultSquareBlock ConnectorBlock ArchiMate3InterfaceIconBlock BPMNGateway ShapeDiamondBlock UMLBoundaryBlock MergeBlock ArchiMate3RoleIconBlock" #" ")
          [[:cylinder 0] [:hexagon 0] [:diamond 0] [:ellipse 0] [:hexagon 90] [:ellipse 0] [:ellipse 0] [:ellipse 0] [:parallelogram 0] [:pill 0]
           [:ellipse 0] [:ellipse 0] [:pill 0] [:ellipse 0] [:ellipse 0] [:trapezoid 180] [:star 0] [:ellipse 0] [:parallelogram 0] [:rect 0]
           [:pill 0] [:cylinder 0] [:pill 0] [:diamond 0] [:triangle 0] [:ellipse 0] [:cloud 0] [:ellipse 0] [:hexagon 90] [:trapezoid 180]
           [:cylinder 90] [:rect 0] [:hexagon 90] [:hexagon 90] [:ellipse 0] [:ellipse 0] [:ellipse 0] [:hexagon 90] [:triangle 0] [:ellipse 0]
           [:rect 0] [:ellipse 0] [:ellipse 0] [:diamond 0] [:diamond 0] [:ellipse 0] [:triangle 180] [:cylinder 90]]))

(def brace-classes
  "The classes of notes that are braces, and the property that says which way. Original: qMf."
  {"BraceNoteBlock" :BraceDirection "UI2BraceNoteBlock" :BraceDirection "NoteBlock" :BracketDirection "BPMNTextAnnotation" :BracketDirection})

(def flipped {:parallelogram :flipped-parallelogram :flipped-parallelogram :parallelogram :left-brace :right-brace :right-brace :left-brace})

(defn shape-and-angle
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

(defn text-aligned [{:keys [TextAlign]}] (case TextAlign "left" :left "right" :right :center))

(defn text-valigned [props]
  (case (or (:TextVAlign props) (:Text_VAlign props)) "top" :top "bottom" :bottom :center))

(def fit-shapes #{:trapezoid :flipped-trapezoid :diamond})

(defn available-width
  "How wide the text of shape `object` can be. Original: rPf."
  [object]
  (let [turned (build/quarter-turned {:rect (get-in object [:data :rect]) :angle (get-in object [:data :angle])})
        o (-> object (assoc-in [:data :rect] (:rect turned)))]
    (:width (render/shape-text-box o))))

(defn fitting-size
  "The largest text size from `size` down that the text of `area` fits `object`'s width in (the
  smallest when it fits in none). Original: tPf."
  [object size plain-text bold?]
  (let [words (remove str/blank? (str/split (or plain-text "") #"\s+"))
        width (available-width object)
        total (when-not (re-find #"[^\x20-\x7E]" (or plain-text "")) (reduce + (map count words)))
        sizes (drop-while #(not= % size) (reverse (text-state/supported-text-sizes object)))
        fits? (fn [s]
                (let [px (render/text-font-sizes s)]
                  (or (and total (<= (* total px) width))
                      (every? #(<= (layout/measure % px (when bold? #{:b})) width) words))))]
    (or (first (filter fits? sizes)) (last sizes))))

(defn with-area
  "`object` with the text of `area` ({:t :m}), sized as it is and aligned as its first line says. Original: APf."
  [object area]
  (let [type (get-in object [:data :object-type])
        soft? (editor/soft-returns? type)
        {:keys [blocks font-size align]} (text/read-area area soft?)]
    (if-not (seq blocks)
      object
      (let [size (build/font-size-key object (* font-size geometry/*scale*))
            shape-type (get-in object [:data :shape-type])
            size (when size
                   (if (or (not= :shape type) (contains? #{:left-brace :right-brace} shape-type))
                     size
                     (fitting-size object (if (contains? fit-shapes shape-type) (text-state/next-text-size object true size) size)
                                   (text/plain area) (boolean (some #(some (fn [l] (some #{:b} (:marks l))) (:leaves %)) blocks)))))]
        (cond-> (assoc-in object [:data :content] (build/blocks-content blocks type))
          align (assoc-in [:data :style :text-align] align)
          size (text-state/set-font-size size))))))

(defn with-text
  "`object` with the text of `props` and its alignment. Original: FPf."
  [object props]
  (-> object
      (assoc-in [:data :style :text-align] (text-aligned props))
      (assoc-in [:data :style :vertical-align] (text-valigned props))
      (with-area (text/text-area props))))

(defn fill-and-line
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

(defn outline-only
  "`object` colored for the line of `style` and drawn outlined or dashed with no fill. Original: ROf."
  [theme object style]
  (let [line (line-color style)
        color (when line (:key (palette/match theme (:css line) (:stroke palette/roles))))]
    (cond-> (assoc-in object [:data :style :deco] (if (dashed? style) :dashes :outline))
      color (assoc-in [:data :style :color] color)
      true (assoc-in [:data :style :no-fill?] true))))

(defn shape-object
  "A shape for block `n`, with its text unless `bare?`. Original: $Pf (with FPf)."
  [db file-id theme elements n & [bare?]]
  (let [[shape turn] (shape-and-angle n)
        {:keys [angle rect]} (build/quarter-turned n)
        style (style-of elements (:props n))
        o (-> (movable-add/new-unstyled-object db {:type :shape :shape-type shape} file-id)
              (update :data dissoc :ideal-size)
              (build/placed rect (mod (+ angle turn) 360)))
        o (if (contains? #{:left-brace :right-brace} shape)
            (outline-only theme o style)
            (fill-and-line theme o style))]
    {:object (if bare? o (with-text o (:props n))) :angle angle}))

(defn text-object [db file-id n]
  (when (text/text-area (:props n))
    {:object (-> (movable-add/new-object db {:type :text} file-id)
                 (build/placed (:rect n) 0)
                 (cond-> (false? (get-in n [:props :FixedWidth])) (assoc-in [:data :autosize] true))
                 (with-text (:props n)))
     :angle 0}))

(defn sticky-object [db file-id theme elements n]
  (let [style (style-of elements (:props n))
        fill (some-> (visible-color (:fill style)) :css)
        color (when fill (:key (palette/sticker-style theme fill)))
        o (-> (simple-note/new-note db file-id {})
              (assoc-in [:data :style :show-author?] false)
              (build/placed (:rect n) 0)
              (cond-> color (assoc-in [:data :style :color] color))
              (with-text (:props n)))]
    {:object (assoc-in o [:data :style :autosize-text?] (some? (get-in n [:props :DynamicFontSize]))) :angle 0}))

(defn frame-style
  "The color and deco of the frame for a container of `style`: its fill's nearest when it has one that
  isn't white, else an outline in its line's. Original: ERf."
  [theme style]
  (let [fill (when-let [css (:css (visible-color (:fill style)))] (:key (palette/match theme css [:frame-bg :own :tint])))
        line (when-let [css (:css (line-color style))] (:key (palette/match theme css [:own])))]
    (if (and fill (not= :white fill))
      {:color fill :deco :fill}
      {:color (or line :light-gray) :deco :outline})))

(defn container-object
  "A frame for container `n` drawn as `style` (see `style-of`) says, titled `title`. Original: ORf."
  [db file-id theme style n title]
  {:object (-> (movable-add/new-unstyled-object db {:type :frame} file-id)
               (update :data #(-> % (dissoc :style) (merge {:frame-type :plain :section true :clip-content false :style (frame-style theme style)})))
               (build/placed (:rect n) 0)
               (assoc-in [:data :content] nil)
               (assoc-in [:data :text] (or title "")))
   :angle 0})

(defn rotated-point
  "Where (`kx`, `ky`) of the rect of block `n` lies, as fractions of its size, turned by its angle about
  its center. Original: IPf."
  [{:keys [rect angle]} kx ky]
  (let [{:keys [x y width height]} rect
        cx (+ x (/ width 2)) cy (+ y (/ height 2))
        dx (* (- kx 0.5) width) dy (* (- ky 0.5) height)
        a (* (/ js/Math.PI 180) angle)]
    {:x (+ cx (- (* dx (js/Math.cos a)) (* dy (js/Math.sin a))))
     :y (+ cy (* dx (js/Math.sin a)) (* dy (js/Math.cos a)))}))

(defn brace-object
  "One of the two braces of a bracket: a left brace at its side, at its angle (the other side's turned
  half way round), drawn with its line. Original: zRf."
  [db file-id theme elements n]
  (let [{:keys [angle]} (build/quarter-turned n)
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
        {:keys [rect]} (build/quarter-turned {:rect box :angle angle})]
    {:object (-> (movable-add/new-unstyled-object db {:type :shape :shape-type :left-brace} file-id)
                 (update :data dissoc :ideal-size)
                 (build/placed rect (mod (+ angle (* 180 side)) 360))
                 (as-> o (outline-only theme o style)))
     :angle nil}))

(defn caption-object
  "The title of a bracket, a text above it. Original: ARf."
  [db file-id n]
  {:object (-> (movable-add/new-object db {:type :text} file-id)
               (build/placed (assoc (:rect n) :y (- (get-in n [:rect :y]) 28) :height 28) 0)
               (assoc-in [:data :autosize] true)
               (assoc-in [:data :style :text-align] :left)
               (with-area (get-in n [:props :Text])))
   :angle nil})
