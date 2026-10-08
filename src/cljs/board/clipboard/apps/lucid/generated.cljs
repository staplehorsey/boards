(ns board.clipboard.apps.lucid.generated
  "The nodes Lucidchart's objects bring with them that are not objects of their own: the lanes of a pool (with
  the lines between them and the titles of the second kind of lane), and what its generators make (a mind map,
  an org chart, a container view, a timeline, a matrix) from the data they carry. Each gives nodes like those
  of board.clipboard.apps.lucid.model: {:id :kind :class :props :rect :z :angle :owner}.
  Original: NGf with yGf, zGf and AGf, and the generators of uIf (main.js:260261-261185)."
  (:require [board.clipboard.apps.lucid.geometry :as geometry]
            [board.clipboard.apps.lucid.read :as read]
            [clojure.string :as str]))

(def ^:private reject! read/reject!)

(def ^:private finite? geometry/finite?)

(defn- lane-sizes
  "The sizes of lanes `v` if they are a list of 1 to 100 positive numbers. Original: yGf."
  [v]
  (when (and (sequential? v) (<= 1 (count v) 100) (every? #(and (finite? %) (pos? %)) v))
    v))

(defn- band
  "How tall the title band of the pool's `props` is: its `size` key (in Lucid's units) when `flag` doesn't turn it
  off and it is less than `limit`, else 0. Original: zGf."
  [props flag size limit]
  (let [v (get props size)
        c (when (number? v) (* geometry/*scale* v))]
    (if (and (not (false? (when flag (get props flag)))) c (finite? c) (< 0 c limit)) c 0)))

(defn- spans
  "[start size] of lanes in the proportions `sizes` that fill `total` from `start`. Original: AGf."
  [sizes start total]
  (let [sum (reduce + sizes)
        sized (map #(* (/ % sum) total) sizes)]
    (mapv vector (reductions + start sized) sized)))

(defn- text-area
  "The text area of `props` that the id at `i` of the list `ids` is. Original: the local b of NGf."
  [props ids i]
  (when (sequential? ids) (get props (keyword (str (get (vec ids) i))))))

(defn lanes
  "The nodes of the lanes of pool `n`, the lines that part its second sort of lanes and their titles; nil when
  it has no lanes. Original: NGf."
  [{:keys [id props rect z]}]
  (let [vertical? (not (false? (:IsPrimaryLaneVertical props)))
        {:keys [x y width height]} rect
        primary (lane-sizes (:PrimaryLane props))
        secondary (let [v (lane-sizes (:SecondaryLane props))] (when (< 1 (count v)) v))
        along (if vertical? height width)
        head (let [h (+ (band props :ShowPrimaryLaneHeader :PrimaryLaneTitleHeight along) (band props nil :PrimaryPoolTitleHeight along))]
               (if (< h along) h 0))
        top (if vertical? head 0)
        side (if secondary (band props :ShowSecondaryLaneHeader :SecondaryLaneTitleHeight (if vertical? width height)) 0)
        base {:z z :angle 0 :owner id}]
    (when primary
      (vec (concat
            (map-indexed (fn [i [at size]]
                           (assoc base :id (str id "/lane-" i) :kind :lane :class "Lane"
                                  :props {:Text (text-area props (:PrimaryLaneTextAreaIds props) i)}
                                  :rect (if vertical?
                                          {:x at :width size :y (+ y top) :height (- height top)}
                                          {:x x :width width :y at :height size})))
                         (spans primary (+ (if vertical? x y) side) (- (if vertical? width height) side)))
            (when secondary
              (let [from (if vertical? (+ y top) (+ x head))
                    parts (spans secondary from (- (if vertical? height width) (- from (if vertical? y x))))
                    line (select-keys props [:LineColor :StrokeStyle :StylePresetId])]
                (concat
                 (map-indexed (fn [i [at]]
                                (assoc base :id (str id "/cross-" i) :kind :block :class "RuleBlock" :props line
                                       :rect (if vertical?
                                               {:x (+ x side) :width (- width side) :y at :height 0}
                                               {:x at :width 0 :y (+ y side) :height (- height side)})))
                              (rest parts))
                 (keep-indexed (fn [i [at size]]
                                 (when-let [area (when (pos? side) (text-area props (:SecondaryLaneTextAreaIds props) i))]
                                   (assoc base :id (str id "/cross-title-" i) :kind :block :class "DefaultTextBlockNew"
                                          :props {:Text area :FixedWidth true :TextAlign (if vertical? "right" "center")}
                                          :rect (if vertical?
                                                  {:x (- x 164) :width 160 :y at :height 28}
                                                  {:x at :width size :y y :height (max 28 side)}))))
                               parts)))))))))

;; ---------------------------------------------------------------------------
;; What a generator carries

(defn actions
  "The objects a generator (the raw object `o`) carries in its :acs, as {:id :Action} like those of the chart:
  blocks with a class and lines, in the order of their z (their own, else their place), each given a z
  between the generator's and the next one. Original: mGf."
  [{:keys [id GeneratorData] :as o}]
  (when (and (= "NoOp" (get-in o [:Action :Action])) (:IsGenerator o) (map? GeneratorData) (sequential? (:acs GeneratorData)))
    (let [props (when (map? (:p GeneratorData)) (:p GeneratorData))
          host (:HostId props)
          z (:ZOrder props)
          valid (vec (keep-indexed (fn [i a]
                                     (when (and (map? a) (map? (:Properties a))
                                                (case (:Action a) "CreateBlock" (string? (:Class a)) "CreateLine" true false))
                                       [i a]))
                                   (:acs GeneratorData)))
          k (count valid)
          sorted (sort-by (fn [[i a]] [(let [zo (get-in a [:Properties :ZOrder])] (if (finite? zo) zo 0)) i]) valid)]
      (map-indexed (fn [m [r a]]
                     {:id (cond (string? (:id a)) (:id a)
                                (and (zero? r) (string? host) (= "CreateBlock" (:Action a))) host
                                :else (str id (if (= "CreateLine" (:Action a)) "/line-" "/block-") r))
                      :Action (assoc-in a [:Properties :ZOrder] (+ (if (finite? z) z 0) (/ (inc m) (inc k))))})
                   sorted))))

;; ---------------------------------------------------------------------------
;; Timelines

(def ^:private timeline-style
  "How the frame of a timeline is drawn. Original: IHf."
  {:FillColor "#ffffffff" :LineColor "#a9afb8ff"})

(defn timeline
  "The nodes of the timeline generator node `n`: a section, and the dates in it. Original: OHf."
  [{:keys [id props z rect]}]
  (when rect
    (let [section-id (str id "/timeline")
          k (* 2 geometry/*scale*)
          location (some-> (:Location props) geometry/point :y)
          at (if (and location (< (:y rect) location) (< location (+ (:y rect) (:height rect)))) location (+ (:y rect) k))
          width (let [t (when (number? (:TimelineWidth props)) (* geometry/*scale* (:TimelineWidth props)))]
                  (if (and t (finite? t) (< 0 t (:width rect))) t (max 1 (- (:width rect) (* 2 k)))))]
      [{:angle 0 :style timeline-style :z z :id section-id :class "Section" :kind :section
        :rect (assoc rect :y (- at k) :height (- (+ (:y rect) (:height rect)) (- at k))) :owner id :props {}}
       {:id (str id "/dates") :kind :dates :class "TimelineDates" :owner section-id :z z :angle 0
        :props (select-keys props [:TimelineStart :TimelineEnd :TimelineUnits :TimelineHighlightWeekends])
        :rect {:x (+ (:x rect) k) :y at :width width :height (* geometry/*scale* 48)}}])))

;; ---------------------------------------------------------------------------
;; Mind maps

(defn- parsed
  "What the JSON text `s` says (with its keys as keywords when `keywords?`), nil when it isn't JSON."
  ([s] (parsed s false))
  ([s keywords?]
   (try (js->clj (js/JSON.parse s) :keywordize-keys keywords?) (catch :default _ nil))))

(defn- collection-items
  "The items of the first collection of `collections` that has the fields `names` and items with an Id, nil for
  none. Original: the local of ZGf."
  [collections names]
  (some (fn [c]
          (let [fields (set (when (map? c)
                              (let [fs (get-in c [:s :Fields])]
                                (when (sequential? fs) (keep #(when (map? %) (:Name %)) fs)))))
                items (when (map? c) (:is c))
                items (when (map? items) (filter #(and (map? %) (string? (:Id %))) (vals items)))]
            (when (and (every? fields names) (seq items)) items)))
        collections))

(defn- item-orders
  "{item id -> its place} of the collection called `id` of `collections`: the order the items of a map were put
  in. Original: QGf."
  [collections id]
  (let [collection (when (string? id) (some #(when (and (map? %) (= id (:id %))) %) collections))
        items (:is collection)]
    (when (map? items)
      (into {} (keep (fn [[k v]]
                       (let [parts (parsed (name k))
                             parts (when (sequential? parts) (mapv #(if (string? %) (or (parsed %) %) %) parts))
                             item (second parts)
                             place (:o v)]
                         (when (and (string? item) (finite? place)) [item place]))))
            items))))

(defn mind-map
  "The topics of the mind map generator node `n`, one for each item of its data, each at the generator's location.
  Original: ZGf."
  [{:keys [id props generator z]}]
  (let [collections (when (sequential? (:cs generator)) (:cs generator))
        items (collection-items collections ["Id" "Text" "ParentId"])
        order (item-orders collections (some-> (get-in generator [:cm :g :Items :id]) (str "_s")))
        by-id (into {} (map (juxt :Id identity)) items)
        fallback (zipmap (sort (keys by-id)) (range (count order) js/Infinity))
        rank (zipmap (sort-by #(get order % (get fallback %)) (keys by-id)) (range))
        topic-id (fn [item] (str id "/topic-" (.padStart (str (get rank (:Id item))) 6 "0") "-" (:Id item)))
        depth (fn depth [item d]
                (when (> d 32) (reject! :invalid-hierarchy))
                (if-let [p (get by-id (:ParentId item))] (inc (depth p (inc d))) 0))
        side (fn side [item d]
               (when (> d 32) (reject! :invalid-hierarchy))
               (when-let [p (get by-id (:ParentId item))]
                 (if (nil? (get by-id (:ParentId p)))
                   (if (= 1 (get props (keyword (str "TreeLoc-\"" (:Id item) "\"")))) :left :right)
                   (side p (inc d)))))
        at (or (some-> (:Location props) geometry/point) (some-> (:BoundingBox props) geometry/point))]
    (when at
      (mapv (fn [item]
              (let [parent (get by-id (:ParentId item))]
                {:angle 0 :level (depth item 0) :z z :id (topic-id item) :class "MindMapTopic" :kind :topic :side (side item 0)
                 :rect {:x (- (:x at) 80) :y (- (:y at) 20) :width 160 :height 40}
                 :owner (if parent (topic-id parent) id) :props {:Text (:Text item)}}))
            items))))

;; ---------------------------------------------------------------------------
;; Org charts and container views

(def ^:private card-size
  "The size of a card (in Lucid's units). Original: jHf."
  {:width 200 :height 80})

(defn- items
  "The items a generator's data holds (5000 at most), as {:key :type :fields :from}: the key of each item the
  item comes from. Original: cHf."
  [generator]
  (let [n (get-in generator [:gs :Items :n])]
    (when (sequential? n)
      (into [] (comp (keep (fn [{:keys [t k f ie]}]
                             (when (and (string? k) (map? f))
                               {:key k :type t :fields f
                                :from (vec (keep #(when (string? (:nf %)) (:nf %)) (when (sequential? ie) ie)))})))
                     (take 5001))
            n))))

(defn- bold-fields
  "The names of the fields that are bold in the text of the cards of `props`. Original: eHf."
  [props]
  (let [b (get-in props [:BlockItemDefaultStyle :text])]
    (set (keep (fn [[k v]] (when (and (string? k) (str/starts-with? k "t_") (true? (:bold v))) (subs k 2)))
               (when (sequential? b) (filter sequential? b))))))

(defn- card-text
  "The text of a card: the values of the `names` its `fields` have, a line for each, the bold ones in bold.
  Original: fHf."
  [fields names bold]
  (let [lines (keep (fn [n] (let [v (get fields (keyword n))]
                              (when (or (number? v) (and (string? v) (not (str/blank? v)))) [n (str v)])))
                    names)
        starts (reductions + 0 (map #(inc (count (second %))) lines))]
    (when (seq lines)
      {:t (str/join "\n" (map second lines))
       :m (vec (keep (fn [[[n v] start]] (when (contains? bold n) {:s start :e (+ start (count v)) :n "b" :v true}))
                     (map vector lines starts)))})))

(defn- default-style
  "The style props a generator's default `k` (a block's or an edge's) says. Original: gHf."
  [props k]
  (let [style (get props k)] (or (:props style) (:block style))))

(defn- card-node
  "The node of a card at `at` (in Lucid's units) of the generator whose rect is `rect`. Original: lHf."
  [owner id at rect text style z]
  {:angle 0 :style style :z z :id id :class "Card" :kind :card
   :rect {:x (+ (:x rect) (* geometry/*scale* (:x at))) :y (+ (:y rect) (* geometry/*scale* (:y at)))
          :width (* geometry/*scale* (:width card-size)) :height (* geometry/*scale* (:height card-size))}
   :owner owner :props {:Text text}})

(defn- tree-layout
  "{key -> {:x :y}} of the trees from `roots`, each node centered over its children, as wide as they are, the
  trees side by side. `children`: key -> keys. Original: kHf."
  [roots children {:keys [sibling level neighbor]}]
  (let [memo (atom {})
        {:keys [width height]} card-size
        span (fn span [k depth]
               (when (> depth 32) (reject! :invalid-hierarchy))
               (or (get @memo k)
                   (let [kids (children k)
                         w (max width (+ (reduce + (map #(span % (inc depth)) kids)) (* sibling (max 0 (dec (count kids))))))]
                     (swap! memo assoc k w)
                     w)))
        place (fn place [acc k from depth]
                (let [kids (children k)
                      mine (span k depth)
                      under (+ (reduce + (map #(span % (inc depth)) kids)) (* sibling (max 0 (dec (count kids)))))]
                  (first (reduce (fn [[acc at] kid] [(place acc kid at (inc depth)) (+ at (span kid (inc depth)) sibling)])
                                 [(assoc acc k {:x (+ from (/ (- mine width) 2)) :y (* depth (+ height level))})
                                  (+ from (/ (- mine under) 2))]
                                 kids))))]
    (first (reduce (fn [[acc at] k] [(place acc k at 0) (+ at (span k 0) neighbor)]) [{} 0] roots))))

(defn org-chart
  "The cards of the org chart generator node `n` (one for each person of its tree) and the lines from each to the
  ones that report to it. Original: AHf."
  [{:keys [id props generator z rect]}]
  (when rect
    (let [people (filterv #(= "tree" (:type %)) (items generator))
          by-key (into {} (map (juxt :key identity)) people)
          boss (into {} (keep (fn [p] (when-let [b (some by-key (:from p))] [(:key p) (:key b)]))) people)
          reports (reduce (fn [acc {:keys [key]}] (if-let [b (boss key)] (update acc b (fnil conj []) key) acc)) {} people)
          roots (map :key (remove #(boss (:key %)) people))
          spacing (get-in props [:LayoutSettings :NodeSpacing])
          sized (fn [v default] (if (and (finite? v) (<= 0 v 1000)) v default))
          at (tree-layout roots #(get reports % []) {:sibling (sized (:SiblingSeparation spacing) 20)
                                                    :level (sized (:LevelSeparation spacing) 100)
                                                    :neighbor (sized (:NeighborSeparation spacing) 40)})
          names (if (sequential? (:FieldNames props)) (filter string? (:FieldNames props)) ["018__Name__"])
          person-id #(str id "/person-" %)
          bold (bold-fields props)
          style (default-style props :BlockItemDefaultStyle)
          edge-color (get-in props [:EdgeItemDefaultStyle :props :LineColor])]
      (when (< (count at) (count people)) (reject! :invalid-hierarchy))
      (vec (concat (map (fn [{:keys [key fields]}] (card-node id (person-id key) (get at key) rect (card-text fields names bold) style z)) people)
                   (map (fn [[child parent]]
                          {:id (str id "/reports-" child) :kind :line :class "Line" :owner id :z z
                           :props {:Shape "elbow" :LineColor (or edge-color "#cccccc")
                                   :Endpoint1 {:Block (person-id parent) :LinkX 0.5 :LinkY 1 :Style "None"}
                                   :Endpoint2 {:Block (person-id child) :LinkX 0.5 :LinkY 0 :Style "None"}}})
                        boss))))))

(defn container-view
  "The sections and cards of the container view generator node `n`: a section for each of its containers
  (and one for the cards in none), laid out in rows, with the cards of the container in it. Original: GHf."
  [{:keys [id props generator z rect]}]
  (when rect
    (let [all (items generator)
          container-types (set (when (sequential? (:ContainerStructureIds props)) (filter string? (:ContainerStructureIds props))))
          containers (filterv #(contains? container-types (:type %)) all)
          container-keys (set (map :key containers))
          others (remove #(contains? container-types (:type %)) all)
          container-of (fn [item] (some container-keys (:from item)))
          loose (remove container-of others)
          groups (concat (map (fn [{:keys [key fields]}] [key (:__Name__ fields)]) containers)
                         (when (seq loose) [[nil nil]]))
          members (group-by container-of others)
          columns (let [c (get-in props [:GeneratorLayoutOptions :containerColumns])] (if (and (number? c) (pos? c)) c 5))
          names (if (sequential? (:FieldNames props)) (filter string? (:FieldNames props)) ["__Name__"])
          bold (bold-fields props)
          {:keys [width height]} card-size
          pitch (+ width 40)
          tall (fn [n] (+ 70 (* n (+ height 20))))
          rows (partition-all columns groups)
          row-height (fn [row] (reduce max (map (fn [[k]] (tall (count (get members k)))) row)))
          offsets (reductions + 0 (map #(+ (row-height %) 40) rows))
          item-style (default-style props :BlockItemDefaultStyle)
          container-style (default-style props :BlockContainerDefaultStyle)]
      (vec (mapcat (fn [[row y]]
                     (mapcat (fn [i [k title]]
                               (let [group-id (str id "/group-" (or k "loose"))
                                     x (* i (+ pitch 40))
                                     cards (get members k)]
                                 (cons {:angle 0 :style container-style :z z :id group-id :class "Section" :kind :section
                                        :rect {:x (+ (:x rect) (* geometry/*scale* x)) :y (+ (:y rect) (* geometry/*scale* y))
                                               :width (* geometry/*scale* pitch) :height (* geometry/*scale* (tall (count cards)))}
                                        :owner id
                                        :props {:Text (when (or (string? title) (number? title)) {:t (str title) :m []})}}
                                       (map-indexed (fn [j {:keys [key fields]}]
                                                      (card-node group-id (str id "/item-" key)
                                                                 {:x (+ x 20) :y (+ y 50 (* j (+ height 20)))}
                                                                 rect (card-text fields names bold) item-style z))
                                                    cards))))
                             (range) row))
                   (map vector rows offsets))))))

;; ---------------------------------------------------------------------------
;; Matrices

(defn- maps-of
  "The maps among the elements of `v`, nil when it is no list. Original: the local k of kIf."
  [v]
  (when (sequential? v) (filter map? v)))

(defn- property-of
  "What a row or column item groups by. Original: the local g of kIf."
  [item]
  (get-in item [:groupingproperty :dict :value]))

(defn- lookups
  "{block's source key -> {field -> value}} of the collections that tell which row and column the blocks are in.
  Original: THf."
  [collections]
  (reduce (fn [acc {:keys [SourceKey Field Value]}]
            (if (and (string? SourceKey) (string? Field)) (assoc-in acc [SourceKey Field] Value) acc))
          {}
          (mapcat (fn [{:keys [s is]}]
                    (let [fields (set (keep #(when (map? %) (:Name %)) (when (map? s) (:Fields s))))]
                      (when (and (map? is) (every? fields ["SourceKey" "Field" "Value"]))
                        (filter map? (vals is)))))
                  collections)))

(defn- header-styles
  "{label -> {:text area :fill color}} of the headers of the matrix `id`: the collection called props-<id> says
  how each is drawn. Original: WHf."
  [collections id]
  (let [items (:is (some #(when (and (map? %) (= (str "props-" id) (:id %))) %) collections))]
    (into {} (keep (fn [c]
                     (let [p (:props c)
                           d (when (string? p) (parsed p true))
                           label (when (map? d) (:t_Label d))]
                       (when (and (map? label) (string? (:t label)))
                         [(:t label) {:text label :fill (:GridContainerHeaderBackground d)}]))))
          (when (map? items) (filter map? (vals items))))))

(defn- labels
  "What each of the row or column `items` is called: its name, else its value, a suffix that makes two alike
  taken off when what is left is another's name. Original: PHf."
  [items]
  (let [named (mapv (fn [{:keys [name value]}]
                      (let [d (if (and (string? name) (not (str/blank? name))) name value)
                            d (if (or (string? d) (number? d)) (str d) "")]
                        (when (> (count d) 100000) (reject! :too-large))
                        [d (not= d name)]))
                    items)
        all (set (map first named))]
    (mapv (fn [[d unnamed?]]
            (let [g (str/replace d #"-\d+-[A-Za-z0-9_.~-]{12}$" "")]
              (if (and unnamed? (not= g d) (contains? all g)) g d)))
          named)))

(defn- grid-lines
  "[start size] of each of `n` columns (or rows) that blocks lie in, the sizes alike: from where the blocks of each
  are, up to `limit`; nil when they don't fit. `spots`: [index start end] of each block. Original: XHf."
  [n limit spots]
  (when (seq spots)
    (let [centers (sort-by first (map (fn [[i group]] [i (/ (+ (reduce min (map second group)) (reduce max (map #(nth % 2) group))) 2)])
                                      (group-by first spots)))
          [k g] (first centers)
          [d m] (last centers)
          size (if (< k d) (/ (- m g) (- d k)) (/ (- limit g) (- n k 0.5)))
          origin (- limit (* n size))]
      (when (and (finite? size) (pos? size)
                 (every? (fn [[i from to]] (and (<= (- (+ origin (* i size)) 1) from) (<= from to) (<= to (+ origin (* (inc i) size) 1)))) spots))
        (mapv (fn [i] [(+ origin (* i size)) size]) (range n))))))

(defn- header-block
  "The node of a header of the matrix: a box with its label in the middle. Original: YHf."
  [base id label styles line rect]
  (let [{:keys [text fill]} (get styles label)]
    (assoc base :id id :kind :block :class "DefaultSquareBlock" :rect rect
           :props {:Text (or text {:t label :m [{:s 0 :e (count label) :n "b" :v true}]})
                   :TextAlign "center" :FillColor (or fill "#ffffff00") :LineColor line})))

(defn- matrix-nodes
  "The nodes of a matrix drawn round the blocks that lie in it: a section for each of its cells, a header for
  each of its columns and rows. nil when the blocks aren't in a grid. Original: $Hf."
  [{:keys [id props generator rect]} row-labels column-labels lookup styles]
  (let [margin (* 2 geometry/*scale*)
        {:keys [x y width height]} rect
        blocks (keep (fn [a]
                       (let [{block-id :id action :Action p :Properties} a
                             r (when (and (= "CreateBlock" action) (string? block-id) (map? p)) (:rect (geometry/placement p)))
                             {:keys [row column]} (lookup block-id)]
                         (when (and r row column) (assoc r :row row :column column))))
                     (maps-of (:acs generator)))
        columns (grid-lines (count column-labels) (- (+ x width) margin) (map (fn [b] [(:column b) (:x b) (+ (:x b) (:width b))]) blocks))
        rows (grid-lines (count row-labels) (- (+ y height) margin) (map (fn [b] [(:row b) (:y b) (+ (:y b) (:height b))]) blocks))
        at (or (some-> (:Location props) geometry/point) {:x (+ x margin) :y (+ y margin)})
        wide (some-> (ffirst columns) (- (:x at)))
        high (some-> (ffirst rows) (- (:y at)))]
    (when (and (seq blocks) columns rows (number? wide) (number? high) (<= 0 wide) (<= 0 high))
      (let [line (let [c (:DynamicMatrixOrganizerLineColor props)] (if (string? c) c "#000000ff"))
            base {:owner id :z ##-Inf :angle 0}]
        (vec (concat (for [[i [row-y row-h]] (map-indexed vector rows)
                           [j [column-x column-w]] (map-indexed vector columns)]
                       (assoc base :id (str id "/cell-" i "-" j) :kind :section :class "Section" :props {} :style {:LineColor line}
                              :rect {:x column-x :y row-y :width column-w :height row-h}))
                     (when (pos? high)
                       (map-indexed (fn [i [column-x column-w]]
                                      (header-block base (str id "/column-" i) (nth column-labels i) styles line
                                                    {:x column-x :y (:y at) :width column-w :height high}))
                                    columns))
                     (when (pos? wide)
                       (map-indexed (fn [i [row-y row-h]]
                                      (header-block base (str id "/row-" i) (nth row-labels i) styles line
                                                    {:x (:x at) :y row-y :width wide :height row-h}))
                                    rows))))))))

(defn matrix
  "The nodes of the dynamic matrix generator node `n`: the cells and headers round its blocks, or a table node of
  its rows and columns. Original: kIf."
  [{:keys [id props generator rect] :as n}]
  (let [collections (maps-of (:cs generator))
        graphs (keep #(when (map? (:p %)) (:p %)) (maps-of (:grapht generator)))
        rows-graph (some #(when (= "RowsGraph" (:Type %)) %) graphs)
        roles (merge (zipmap (map :value (maps-of (:GroupByProperties rows-graph))) ["Row" "Column"])
                     (into {} (keep (fn [{:keys [uB value]}] (when (string? (:value uB)) [(:value uB) value])))
                           (maps-of (:GroupedNodesTypeByGroupingProperty rows-graph))))
        all (some (fn [c] (let [is (:is c)
                                items (when (map? is) (filter #(and (map? %) (string? (:keyvalue %))) (vals is)))]
                            (when (seq items) items)))
                  collections)
        order (item-orders collections (some #(when (= "SortedGraph" (:Type %)) (:OrderCollectionId %)) graphs))
        picked (fn [role limit]
                 (vec (take limit (sort-by (juxt #(get order (:keyvalue %) ##Inf) :keyvalue)
                                           (filter #(= role (get roles (property-of %))) all)))))
        indexed (fn [items] (into {} (map-indexed (fn [i item] [[(property-of item) (:value item)] i])) items))
        rows (picked "Row" 60)
        columns (picked "Column" 30)
        row-index (indexed rows)
        column-index (indexed columns)
        by-source (lookups collections)
        row-labels (labels rows)
        column-labels (labels columns)
        shape (or (some-> (geometry/placement {:BoundingBox (:Location props)}) :rect) rect)]
    (when (and shape (seq all))
      (or (when rect
            (not-empty (matrix-nodes n row-labels column-labels
                                     (fn [block-id] (let [fields (get by-source block-id)]
                                                      {:row (some row-index fields) :column (some column-index fields)}))
                                     (header-styles collections id))))
          [{:columns column-labels :angle 0 :rows row-labels :z ##-Inf :id (str id "/matrix") :class "Matrix" :kind :matrix
            :rect shape :owner id :props {}}]))))

(defn generated
  "The nodes the generator node `n` makes of the data it carries, nil when it makes none. Original: the generators
  of uIf."
  [n]
  (case (:class n)
    "TimelineGenerator" (timeline n)
    "IntelligentMindMapGenerator" (mind-map n)
    "OrgChart2018" (org-chart n)
    "ContainerView" (container-view n)
    "DynamicMatrixGenerator" (matrix n)
    nil))
