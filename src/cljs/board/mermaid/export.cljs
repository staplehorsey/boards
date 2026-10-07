(ns board.mermaid.export
  "Copying the selected shapes and connectors as Mermaid flowchart text. The
  objects become the graph the layout works on (board.layout.model/build-graph,
  the original's F0e), and the graph becomes text: a node declared where it first
  appears, edges as `from --> to`, a shape holding shapes as a subgraph, and the
  colors as classDef, style and linkStyle lines. Original: w9e, v9e, t9e, p9e,
  m9e, g9e, a9e, X8e, U8e, i9e and j9e (main.js:269409-269555, 472143-472208).
  Sequence diagrams are text of their own: a namespace that knows them adds its
  exporter with register-exporter!."
  (:require [app.snackbar.state]
            [board.layout.model :as model]
            [board.selection.state]
            [board.layout.state :as layout]
            [clojure.string :as str]
            [red.color :as color]
            [theme.model :as m]
            [theme.model.token :as token]
            [theme.state :as theme]
            [uni.flow :as flow]))

;; ---------------------------------------------------------------------------
;; Exporters: what a selection becomes as text

(defonce ^:private exporters (atom []))

(defn register-exporter!
  "Adds an exporter: {:applies? (fn [objects]) :text (fn [objects theme])}. The
  first one that applies to the selection writes it; the flowchart is the last."
  [exporter]
  (swap! exporters conj exporter)
  nil)

;; ---------------------------------------------------------------------------
;; The flowchart

(def ^:private brackets
  "The brackets a shape's label is written in. Original: W8e."
  {:trapezoid ["[/" "\\]"] :triangle ["{" "}"] :pill ["([" "])"] :flipped-parallelogram ["[\\" "\\]"]
   :cloud ["((" "))"] :star ["{{" "}}"] :parallelogram ["[/" "/]"] :hexagon ["{{" "}}"]
   :diamond ["{" "}"] :cylinder ["[(" ")]"] :ellipse ["((" "))"] :rect ["[" "]"]})

(def ^:private directions
  "Original: k9e."
  {:orientation/td "TD" :orientation/bt "BT" :orientation/lr "LR" :orientation/rl "RL"})

(defn- label-text
  "A label's lines as one line of Mermaid, nil when there is none. Original: V8e."
  [lines]
  (let [s (if (sequential? lines) (str/join "\n" lines) lines)]
    (when-not (str/blank? s) (str/replace s "\n" "<br>"))))

(defn- node-text
  "A node as it is written: its id, with its shape and label when `declare?`.
  Original: X8e."
  [{:keys [id label shape rotation]} declare?]
  (if declare?
    (let [[l r] (if (and (= :trapezoid shape) (= 180 rotation))
                  ["[\\" "/]"]
                  (get brackets (or shape :rect) ["[" "]"]))
          text (label-text label)
          text (if (and text (re-find #"[(){}\[\]|/\\]" text)) (str "\"" text "\"") text)]
      (cond text (str id l text r)
            shape (str id l " " r)
            :else id))
    id))

(defn- arrow
  "The arrow of an edge with `from-end` and `to-end` heads, in `line` style.
  Original: U8e."
  [{:keys [from-end to-end line-style]}]
  (if (= :invisible line-style)
    "~~~"
    (let [head (fn [e] (case e :arrow ">" :circle "o" :diamond "x" ""))
          tail (case from-end :arrow "<" :circle "o" :diamond "x" "")
          to (head to-end)
          line (case line-style :dashes "-.-" :fill "==" "--")
          extra (when (= "" to) (case line-style :dashes nil :fill "=" "-"))]
      (str tail line extra to))))

(defn- edge-line
  "One edge as a line of text. The line is written from the end the arrow
  points to, if only the start has a head. Original: a9e."
  [all-nodes local-nodes written indent {:keys [from to label from-end to-end] :as edge}]
  (let [flipped? (and from-end (not to-end))
        edge (cond flipped? (-> edge (assoc :from to :to from :to-end from-end) (dissoc :from-end))
                   (and from-end to-end (not= from-end to-end)) (dissoc edge :from-end)
                   :else edge)
        {:keys [from to]} edge
        a (or (get local-nodes from) (get all-nodes from))
        b (or (get local-nodes to) (get all-nodes to))
        declare? (fn [n id] (and n (not (contains? written id)) (not (:children n))))
        from-text (if a (node-text a (declare? a from)) from)
        to-text (if b (node-text b (declare? b to)) to)
        label (label-text (:label edge))]
    (if label
      (str indent from-text " " (arrow edge) "|" label "| " to-text)
      (str indent from-text " " (arrow edge) " " to-text))))

(defn- edges-text
  "The edges' lines, with what they have written, the edge counter and the edge
  styles so far. Original: g9e."
  [{:keys [edges all-nodes local-nodes written indent edge-idx edge-styles]}]
  (reduce (fn [[lines written idx styles] {:keys [from to style] :as edge}]
            [(conj lines (edge-line all-nodes local-nodes written indent edge))
             (conj written from to)
             (inc idx)
             (if (seq style) (conj styles [idx style]) styles)])
          [[] written edge-idx edge-styles]
          edges))

(defn- subgraph-header
  "Original: $8e."
  [{:keys [id label]}]
  (let [text (label-text label)
        quoted (when (and text (re-find #"[(){}\[\]|/\\]" text)) (str "\"" text "\""))
        plain? (or (= text id) (re-find #"\s" (str id)))]
    (cond plain? (str "subgraph " (or text id))
          text (str "subgraph " id "[" (or quoted text) "]")
          :else (str "subgraph " id))))

(defn- level-text
  "The lines of one level of the graph (the nodes and the edges among them),
  the written nodes, the edge counter and the node and edge styles. Original: m9e."
  [{:keys [nodes edges indent all-nodes written edge-idx]}]
  (let [by-from (group-by :from edges)
        ids (set (keys nodes))
        target-index (fn [e] (or (:index (get all-nodes (:to e))) 999999))
        initial written
        [lines written idx node-styles edge-styles]
        (reduce
         (fn [[lines written idx node-styles edge-styles] {:keys [id children style] :as node}]
           (if children
             (let [sub (level-text {:nodes (:nodes children) :edges (:edges children) :indent (str indent "    ")
                                    :all-nodes all-nodes :written written :edge-idx idx})
                   header (concat [(str indent (subgraph-header node))]
                                  (:output-lines sub)
                                  [(str indent "end")])
                   node-styles (cond-> node-styles (seq style) (conj [id style]))
                   node-styles (into node-styles (:node-styles sub))
                   edge-styles (into edge-styles (:edge-styles sub))
                   [out written idx edge-styles]
                   (edges-text {:edges (sort-by target-index (get by-from id)) :all-nodes all-nodes :local-nodes nodes
                                :written (:written sub) :indent indent :edge-idx (:edge-idx sub) :edge-styles edge-styles})]
               [(into (into lines header) out) written idx node-styles edge-styles])
             (let [out-edges (sort-by target-index (get by-from id))
                   [lines written idx edge-styles]
                   (cond
                     (seq out-edges)
                     (let [[out written idx edge-styles]
                           (edges-text {:edges out-edges :all-nodes all-nodes :local-nodes nodes :written written
                                        :indent indent :edge-idx idx :edge-styles edge-styles})]
                       [(into lines out) written idx edge-styles])

                     (and (contains? written id) (not (contains? initial id)))
                     [lines written idx edge-styles]

                     (contains? initial id)
                     [(conj lines (str indent id)) written idx edge-styles]

                     :else
                     [(conj lines (str indent (node-text node true))) (conj written id) idx edge-styles])]
               [lines written idx (cond-> node-styles (seq style) (conj [id style])) edge-styles])))
         [[] written edge-idx [] []]
         (sort-by #(or (:index %) 0) (vals nodes)))
        ;; The edges that start outside this level's nodes.
        [out written idx edge-styles]
        (edges-text {:edges (remove #(contains? ids (:from %)) edges) :all-nodes all-nodes :local-nodes nodes
                     :written written :indent indent :edge-idx idx :edge-styles edge-styles})]
    {:output-lines (into lines out) :written written :edge-idx idx :node-styles node-styles :edge-styles edge-styles}))

(defn- style-declaration
  "`k:v,k:v` for a style map. Original: h9e (Y8e)."
  [style]
  (str/join "," (map (fn [[k v]] (str (name k) ":" v (when (number? v) "px"))) style)))

(defn- node-style-lines
  "The classDef, class and style lines of the nodes' styles: nodes in the same
  style share a class when more than two do. Original: i9e."
  [styles]
  (let [groups (sort-by #(ffirst %) (vals (group-by second styles)))]
    (first
     (reduce (fn [[lines n] group]
               (if (> (count group) 2)
                 (let [cls (str "style" n)]
                   [(into lines [(str "classDef " cls " " (style-declaration (second (first group))))
                                 (str "class " (str/join "," (sort (map first group))) " " cls)])
                    (inc n)])
                 [(into lines (map (fn [[id style]] (str "style " id " " (style-declaration style))) group)) n]))
             [[] 0] groups))))

(defn- edge-style-lines
  "The linkStyle lines. Original: j9e."
  [styles]
  (mapv (fn [group]
          (str "linkStyle " (str/join "," (sort (map first group))) " " (style-declaration (second (first group)))))
        (sort-by #(ffirst %) (vals (group-by second styles)))))

(defn- all-nodes
  "Every node of the graph level `nodes`, by id, nested ones too. Original: l9e."
  [nodes]
  (reduce-kv (fn [acc id node]
               (let [acc (assoc acc id node)]
                 (if-let [c (:children node)] (into acc (all-nodes (:nodes c))) acc)))
             {} nodes))

;; ---------------------------------------------------------------------------
;; From objects to the graph and its colors

(def ^:private overrides
  "Colors that are not the theme's own in a shape's fill base and stroke.
  Original: vHb."
  {:light-gray {:fill-base "#F2F5F7" :stroke "oklch(85% 0.019119 248)"}
   :silver {:fill-base "#E3E8ED" :stroke "oklch(74% 0.024853 248)"}
   :default {:fill-base "#CED8E0" :stroke "oklch(62% 0.028346 248)"}})

(defn- deco-of [object default] (or (get-in object [:data :style :deco]) default))
(defn- color-of [object] (or (get-in object [:data :style :color]) :default))

(defn- node-style
  "The colors of a shape: the stroke, the fill and the text color, and the dashes.
  Nil for a filled shape of the default color. Original: F0e's style (yHb, Hz, Gz
  and the text color token)."
  [theme object]
  (let [color (color-of object)
        deco (deco-of object :outline)
        text-only? (and (#{:outline :dashes} deco) (get-in object [:data :style :no-fill?]))]
    (when-not (and (= :default color) (= :fill deco))
      (let [stroke (if (and (= :white color) (not text-only?))
                     "oklch(85% 0.019119 248)"
                     (or (get-in overrides [color :stroke]) (m/csscol theme color)))
            fill (cond (= :fill deco) (m/csscol theme color)
                       text-only? "transparent"
                       :else (color/tint (or (get-in overrides [color :fill-base]) (m/csscol theme color)) 0.2))]
        (cond-> {:stroke stroke :fill fill}
          (not text-only?) (assoc :color (token/token->light-csscol (if (= :fill deco) :text-auto :text) color theme))
          (= :dashes deco) (assoc :stroke-dasharray "5 5"))))))

(defn- edge-style
  "The color and dashes of a connector's line, nil for the default outline.
  Original: d_e."
  [theme connector]
  (let [color (color-of connector)
        deco (deco-of connector :outline)
        text-color (get-in connector [:data :style :text-color] :default)
        bg (when-not (= :fill deco) (get-in connector [:data :style :bg-deco]))
        custom-text? (and (not= :default text-color) (not= bg text-color))]
    (when-not (and (= :default color) (= :outline deco) (not custom-text?))
      (let [style (cond-> {:stroke (m/csscol theme color)}
                    custom-text? (assoc :color (m/csscol theme text-color)))]
        (cond-> style (= :dashes deco) (assoc :stroke-dasharray "5 5"))))))

(defn- end-of [connector k]
  (let [e (get-in connector [:data k])] (when-not (= :plain e) e)))

(defn- as-nodes
  "The graph's nodes as {id node}, nested ones in :children {:nodes :edges}."
  [theme {:keys [children edges]}]
  {:nodes (into {} (map (fn [{:keys [id object] :as n}]
                          [id (cond-> (assoc n :style (node-style theme object))
                                (:children n) (assoc :children (as-nodes theme (:children n))))]))
                children)
   :edges (mapv (fn [{:keys [connector] :as e}]
                  (assoc e :style (edge-style theme connector)
                         :from-end (end-of connector :from-endpoint) :to-end (end-of connector :to-endpoint)
                         :line-style (case (deco-of connector :outline) :dashes :dashes :fill :fill nil)))
                edges)})

(defn flowchart-text
  "The Mermaid flowchart of `objects` (shapes and connectors), nil without a
  shape. Original: t9e with p9e."
  [objects theme]
  (let [objects (filter #(or (= :shape (get-in % [:data :object-type])) (model/connector? %)) objects)
        nodes (remove model/connector? objects)
        direction (model/direction-of nodes (filter model/connector? objects))
        graph (model/build-graph objects direction)
        {:keys [nodes edges]} (as-nodes theme graph)]
    (when (seq nodes)
      (let [index (all-nodes nodes)
            {:keys [output-lines node-styles edge-styles]}
            (level-text {:nodes nodes :edges edges :indent "    " :all-nodes index :written #{} :edge-idx 0})]
        (str/join "\n" (concat [(str "flowchart " (get directions direction "TD"))
                                "    classDef default text-wrap:true,white-space:normal;"]
                               output-lines
                               (node-style-lines node-styles)
                               (edge-style-lines edge-styles)))))))

(register-exporter! {:applies? (fn [objects] (some #(= :shape (get-in % [:data :object-type])) objects))
                     :text flowchart-text})

;; ---------------------------------------------------------------------------
;; Copying

(defn selection-objects
  "The objects Copy as Mermaid works on: the selected ones and what is in them,
  with the connectors between those. Original: $5e over the selection."
  [db vk]
  (layout/subject db (:file-id vk) (flow/sub db :board.selection.state/selected-object-ids vk)))

(defn can-export?
  "Whether the selection can be copied as Mermaid. Original: r9e."
  [db vk]
  (let [objects (selection-objects db vk)]
    (boolean (some #((:applies? %) objects) @exporters))))

(defn export-text
  "The Mermaid text of the selection, nil when nothing in it exports."
  [db vk]
  (let [objects (selection-objects db vk)
        theme (flow/sub db ::theme/theme (:file-id vk))]
    (some (fn [{:keys [applies? text]}] (when (applies? objects) (text objects theme))) @exporters)))

(defn copy-as-mermaid!
  "Puts the selection's Mermaid text on the clipboard. Original: w9e."
  [db vk]
  (when-let [text (export-text db vk)]
    (-> (js/navigator.clipboard.writeText text)
        (.then #(flow/dispatch :app.snackbar.state/show-snackbar
                               {:title "Copied as Mermaid" :icon :check-square-outline-20
                                :icon-color "oklch(73% 0.108778 184)"})))
    nil))
