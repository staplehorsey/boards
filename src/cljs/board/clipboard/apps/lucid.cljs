(ns board.clipboard.apps.lucid
  "Pasting what Lucidchart wrote on the clipboard (read by board.clipboard.apps.lucid.read, its nodes
  made by board.clipboard.apps.lucid.model). Blocks are the object their kind is: shapes of the kind their
  class says (a rectangle, a decision is a diamond, a terminator a pill, ...), text, sticky notes, code,
  videos (links), dividers, freehand drawings, emoji and pictures, tables (a table block, a notation table,
  a legend, a timeline, a milestone's mark and its text), cards, icons (the library's, when it has the
  name), callouts (annotations), braces, frames (the containers), the lanes of pools and the interface
  blocks of mockups (wireframe components and the devices round them, at the scale the devices say). What a
  generator makes of the data it carries comes with them: a mind map, an org chart, a container view, a
  timeline, a matrix. Lines are connectors between the blocks they join (straight, elbow or through the
  points of a curve); groups are groups. What a block lies in (its group, or the container it is within)
  holds it. Text keeps its bold, italic, strikethrough and links and its lists, and its size is the
  nearest the object has, a shape's made smaller to fit. Colors go to the theme's nearest
  (board.clipboard.apps.palette). What the original leaves out (hotspots, actions) is left out.
  Original: LSf with ESf, kSf, $Pf, ySf, tSf, nSf, qSf, MOf, ROf, TOf, FPf, APf, tPf, ORf, ERf, PFf, JOf
  and Hzf (main.js:260100-263615, 469760-469800)."
  (:require [board.clipboard.apps.build :as build]
            [board.clipboard.apps.connector :as connector]
            [board.clipboard.apps.lucid.common :refer [color-of style-of dashed? shape-object text-object sticky-object frame-style container-object rotated-point brace-object caption-object]]
            [board.clipboard.apps.lucid.geometry :as geometry]
            [board.clipboard.apps.lucid.icons :as icons]
            [board.clipboard.apps.lucid.kinds :as kinds]
            [board.clipboard.apps.lucid.mockup :as mockup]
            [board.clipboard.apps.lucid.model :as model]
            [board.clipboard.apps.lucid.read :as read]
            [board.clipboard.apps.lucid.tables :as tables]
            [board.clipboard.apps.lucid.text :as text]
            [board.clipboard.apps.lucid.widgets :as widgets]
            [board.clipboard.apps.objects :as objects]
            [board.clipboard.apps.palette :as palette]
            [clojure.string :as str]
            [common.reactions.state.emoji]
            [editor.core.model.emoji :as emoji]
            [geom.rect :as rect]
            [icon.state]
            [theme.state]
            [uni.flow :as flow]))

(def ^:private finite? rect/finite-number?)

(def read-clip
  "What a clipboard ({:text :html}) holds of Lucidchart objects, see board.clipboard.apps.lucid.read."
  read/read-clip)


(def ^:private text-classes #{"UMLTextBlock" "TextBlock" "DefaultTextBlock" "DefaultTextBlockNew" "AutoGrowTextBlock"})
(def ^:private sticky-classes #{"StickiesStickyNoteBlock" "StickyNoteBlock" "DefaultStickyNoteBlock"})

(defn- emoji-block?
  "Whether the props of a block say it is an emoji (a service of emoji, or a picture of one). Original: bMf."
  [props]
  (or (= "emoji" (:service props))
      (some #(re-find #"https://[^/?#]+/app/spark/import/emoji/svg\d*/[0-9A-Fa-f]{2,6}(?:-[0-9A-Fa-f]{2,6}){0,9}\.svg" (str (get-in props [% :url])))
            [:FillColor :ImageFillProps])))

(def ^:private chart-kinds {"LucidCardBlock" :card "TimelineBlock" :timeline "TimelineMilestoneBlock" :milestone "LegendBlockV2" :legend})

(defn- block-kind
  "What kind of object block `n` makes, nil for none. Original: oMf."
  [{:keys [class props] :as n}]
  (cond
    (contains? #{"HotspotBlock" "ActionBlock"} class) nil
    (contains? text-classes class) :text
    (contains? sticky-classes class) :sticky
    (contains? #{"DefaultCodeBlock" "CodeBlock"} class) :code
    (= "YouTubeVideoBlock" class) :video
    (contains? #{"DividerBlock" "RuleBlock"} class) :divider
    (= "FreehandDrawingBlock" class) :freehand
    (emoji-block? props) :emoji
    (or (get-in props [:ImageFillProps :url]) (get-in props [:FillColor :url])) :image
    (contains? #{"DefaultTableBlock" "DataLinkingCollectionLinkedTableBlock"} class) :table
    (tables/notation-table? class) :notation-table
    (contains? chart-kinds class) (chart-kinds class)
    (model/pool? n) :pool
    (contains? #{"BracketBlock" "BraceBlock"} class) nil
    (= "CalloutSquareBlock" class) :callout
    (widgets/widget class props) :mockup
    (true? (:Magnetize props)) :container
    (icons/icon-class? class) :icon
    :else :shape))

(defn- title-of
  "The text a container is titled with: that of the first of its text areas that has one. Original: DRf."
  [props]
  (some (fn [k] (text/plain (get props k))) [:FrameTitle :FloatingTitle :Title :Text]))

(defn- block-object
  "The {:object :angle} of block `n`, nil when it makes none. Original: kSf."
  [db file-id theme elements icon-index n]
  (case (block-kind n)
    :text (text-object db file-id n)
    :sticky (sticky-object db file-id theme elements n)
    :code (kinds/code-object db file-id n)
    :video (or (kinds/video-object db file-id n) (shape-object db file-id theme elements n true))
    :divider (kinds/divider-object db file-id theme elements n)
    :freehand (kinds/freehand-object file-id theme n)
    :emoji (or (kinds/emoji-object db file-id n) (kinds/image-object db file-id theme n))
    :image (kinds/image-object db file-id theme n)
    :callout (kinds/callout-object db file-id theme elements n)
    :icon (kinds/icon-object db file-id @icon-index n)
    :mockup (let [{:keys [rect]} (build/quarter-turned n)
                  style (style-of elements (:props n))]
              (or (some-> (mockup/widget-objects db file-id theme #(contains? (:ids @icon-index) %) (widgets/widget (:class n) (:props n)) rect (:fill style))
                          (assoc :angle 0))
                  (shape-object db file-id theme elements n)))
    :table (or (tables/table-object db file-id theme (:fill (style-of elements (:props n))) n)
               (shape-object db file-id theme elements n))
    :notation-table (tables/notation-object db file-id theme n)
    :card (kinds/card-object db file-id theme elements n)
    :milestone (kinds/milestone-object db file-id theme elements n)
    :timeline (or (tables/timeline-object db file-id theme n (:fill (style-of elements (:props n))))
                  (shape-object db file-id theme elements n true))
    :legend (or (tables/legend-object db file-id theme n)
                (shape-object db file-id theme elements n))
    :shape (shape-object db file-id theme elements n)
    :container (container-object db file-id theme (style-of elements (:props n)) n (title-of (:props n)))
    :pool (let [style (style-of elements (:props n))
                title (some (fn [k] (text/plain (get (:props n) k))) [:FloatingTitle :poolPrimaryTitleKey])]
            (when (or title (= :fill (:deco (frame-style theme style))))
              (container-object db file-id theme style n title)))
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

(defn- line-connector
  "A connector from end `from` to end `to`, through `points`, drawn as line `props` says. Original: tSf."
  [db vk theme props from to points]
  (let [c (connector/make db vk {:type (if (= "elbow" (:Shape props)) :elbow :straight) :from from :to to :points points})
        color (let [lc (:LineColor props)
                    css (if (contains? #{nil "unset"} lc) "#3a414a" (:css (color-of lc)))]
                (when css (:key (palette/match theme css [:own]))))]
    (cond-> (-> c
                (assoc-in [:data :from-endpoint] (get endpoints (get-in props [:Endpoint1 :Style])))
                (assoc-in [:data :to-endpoint] (get endpoints (get-in props [:Endpoint2 :Style]))))
      color (assoc-in [:data :style :color] color)
      (dashed? {:stroke-style (:StrokeStyle props)}) (assoc-in [:data :style :deco] :dashes))))

(defn- control-point
  "A point off the middle of the line from `a` to `b`, to bend a cyclical line through. Original: uSf."
  [a b]
  {:x (+ (/ (+ (:x a) (:x b)) 2) (* 0.2 (- (:y b) (:y a)))) :y (- (/ (+ (:y a) (:y b)) 2) (* 0.2 (- (:x b) (:x a))))})

(defn- with-label [object props]
  (if-let [{:keys [blocks anchor]} (label-text props)]
    (let [content (build/blocks-content blocks :connector)]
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
        [(with-label (line-connector db vk theme props from to [(control-point (:pos from) (:pos to))]) props)
         (line-connector db vk theme props to from [(control-point (:pos to) (:pos from))])]
        [(with-label (line-connector db vk theme props from to bends) props)]))))

;; ---------------------------------------------------------------------------
;; The conversion

(defn- convert-nodes
  "The conversion of the chart in the JSON text `content` whose normalized nodes are `normalized`, see `convert`."
  [db {:keys [file-id] :as vk} content {:keys [nodes by-id elements]}]
  (let [
        theme (flow/sub db :theme.state/theme file-id)
        icon-index (delay (icons/index (map name (keys (flow/sub db :icon.state/icons)))))
        made (reduce (fn [made n]
                       (let [m (case (:kind n)
                                 :block (block-object db file-id theme elements icon-index n)
                                 :brace (brace-object db file-id theme elements n)
                                 :caption (caption-object db file-id n)
                                 :lane (container-object db file-id theme (dissoc (style-of elements (:props (get by-id (:owner n)))) :fill) n
                                                         (title-of (:props n)))
                                 :group {:object (build/group-object file-id nil) :angle 0}
                                 :topic (kinds/topic-object db file-id n)
                                 :card (kinds/generated-card-object db file-id theme n)
                                 :section (container-object db file-id theme (style-of {} (or (:style n) {})) n (title-of (:props n)))
                                 :dates (tables/dates-object db file-id theme n)
                                 :matrix (tables/matrix-object db file-id theme n)
                                 :activity (container-object db file-id theme (style-of elements (:props n)) n
                                                             (let [t (:Title (:props n))] (when (string? t) (text/plain {:t t}))))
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
        parts (fn [id] (map-indexed (fn [i o] [(str id "/part-" i) o]) (:parts (get made id))))
        objects (merge (into {} (map (fn [[id m]] [id (:object m)])) made)
                       (into {} (mapcat (fn [[id _]] (parts id))) made)
                       lines)
        ids (fn [n] (concat [(:id n)] (map first (parts (:id n))) [(str (:id n) "/back")]))
        parents (into {} (mapcat (fn [n] (map (fn [id] [id (:parent n)]) (ids n)))) nodes)
        result (objects/inherit-mindmap-styles (build/nest objects (mapcat ids nodes) parents))
        table-items (vec (mapcat #(:items (get made (:id %))) nodes))]
    (when (seq result)
      (cond-> {:objects result :copy-id [:lucid file-id (hash content)]}
        (seq table-items) (assoc :table-items table-items)
        ;; An icon was looked for in a library that hasn't loaded.
        (and (realized? icon-index) (not (flow/sub db :icon.state/index-loaded?))) (assoc :icon-index-missing? true)))))

(defn- convert-chart
  "The conversion of the chart in the JSON text `content`, see `convert`: at the scale its devices say."
  [db vk content]
  (let [chart (read/parse content)
        normalized (model/normalize chart)
        scale (widgets/device-scale (:nodes normalized))]
    (binding [geometry/*scale* scale]
      (convert-nodes db vk content (if (= 0.8 scale) normalized (model/normalize chart))))))

(defn convert
  "The objects of the Lucidchart objects read from the clipboard (`read-clip`) for the board of `vk`:
  {:objects [object] :copy-id id}, nil when it holds none that can be made. Original: ESf."
  [db vk {:keys [content]}]
  (try
    (binding [text/*emoji* (let [emojis (flow/sub db :common.reactions.state.emoji/emojis)
                                 aliases (flow/sub db :common.reactions.state.emoji/aliases)]
                             (when (seq emojis) #(emoji/native emojis aliases %)))]
      (convert-chart db vk content))
    (catch :default e
      (if-let [err (read/error-of e)]
        {:error err}
        (do (js/console.warn "Failed to prepare Lucid clipboard" e)
            {:error {:reason :conversion-failed}})))))
