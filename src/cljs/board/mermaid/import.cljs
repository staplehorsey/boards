(ns board.mermaid.import
  "Pasting Mermaid flowchart text onto a board: the nodes become shapes (their
  kind by the brackets they were written in), the links become connectors
  with the label, line and ends the arrow was written with, the subgraphs
  become silver rects holding their nodes, and the lot is laid out in layers
  flowing as the diagram's direction says, around the middle of the view.
  Colors given in classDef, style and linkStyle lines become the nearest of
  the theme's. Original: M4f (paste: text starting with graph or flowchart and
  a direction, undo/paste-mermaid), X5e (parse), m_e (node sizes), w0e
  (layout), c_e (a node's color and line from its style; XSa the nearest
  theme color)."
  (:require [board.connector.state.add :as connector-add]
            [board.grid.state]
            [board.layout.state :as layout]
            [board.mermaid.parse :as parse]
            [board.movable.state.add :as movable-add]
            [board.object.state.add :as object-add]
            [board.object.state.upd :as upd]
            [board.selection.state :as selection]
            [board.text.layout :as text-layout]
            [board.undo.state :as undo]
            [clojure.string :as str]
            [theme.state]
            [uni.flow :as flow]))

;; ---------------------------------------------------------------------------
;; The nearest theme color of a CSS color. Original: XSa (JSa reads the
;; color as hue, saturation and lightness; KSa tells a grey).

(defonce ^:private color-ctx
  (delay (let [canvas (js/document.createElement "canvas")]
           (set! (.-width canvas) 1)
           (set! (.-height canvas) 1)
           (.getContext canvas "2d" #js {:willReadFrequently true}))))

(defn- css->rgba
  "[r g b a] of the CSS color `css` (any the browser reads, oklch too), nil
  when it isn't one."
  [css]
  (let [^js ctx @color-ctx
        probe (fn [fallback]
                (.clearRect ctx 0 0 1 1)
                (set! (.-fillStyle ctx) fallback)
                (set! (.-fillStyle ctx) css)
                (.fillRect ctx 0 0 1 1)
                (let [d (.-data (.getImageData ctx 0 0 1 1))]
                  [(aget d 0) (aget d 1) (aget d 2) (/ (aget d 3) 255)]))
        a (probe "#010203")
        b (probe "#fdfcfb")]
    ;; A color the browser refused leaves the fallback: the two probes then differ.
    (when (= a b) a)))

(defn- transparent? [css]
  (or (= "transparent" (some-> css str/trim str/lower-case))
      (some-> (css->rgba css) (nth 3) zero?)))

(defn- hsl
  "[hue saturation value] of [r g b]: hue in degrees, the others 0 to 1 (the
  tuple JSa makes, read by KSa and hSa; checked against the reference's picks)."
  [[r g b]]
  (let [r (/ r 255) g (/ g 255) b (/ b 255)
        mx (max r g b) mn (min r g b) d (- mx mn)
        l mx
        s (if (zero? mx) 0 (/ d mx))
        h (cond (zero? d) 0
                (= mx r) (* 60 (mod (/ (- g b) d) 6))
                (= mx g) (* 60 (+ 2 (/ (- b r) d)))
                :else (* 60 (+ 4 (/ (- r g) d))))]
    [h s l]))

(defn- grey?
  "Original: KSa."
  [[_ s l]]
  (<= (* 100 l) (+ 5.28529665 (* 112.208327 (js/Math.exp (* 100 s -0.0318933354))))))

(defn- css-hsl [css] (hsl (or (css->rgba css) [255 255 255 1])))

(def ^:private neutral-keys
  "The theme colors the original's palette gives no CSS color: they read as white
  there (checked: a fill of #ddd comes out white)."
  #{:white :light-gray :silver :default})

(defn- circular-distance [a b] (let [d (js/Math.abs (- a b))] (min d (- 360 d))))

(defn nearest-color
  "The key of the theme's color nearest the CSS color `css`: a grey is matched on
  brightness among the grey ones, any other on hue among the others; `default`
  when `css` is missing or transparent. Original: XSa."
  [theme css default]
  (if (or (str/blank? css) (transparent? css))
    default
    (let [[h _ v :as color] (css-hsl css)
          grey (grey? color)
          css-of (fn [[k c]] (when-not (neutral-keys k) (:css-color c)))
          colors (->> (:colors theme)
                      (remove (fn [[k _]] (= :text k)))
                      (filter (fn [e] (= grey (grey? (css-hsl (css-of e)))))))
          pick (fn [e] (let [[ch _ cv] (css-hsl (css-of e))]
                         (if grey (js/Math.abs (- v cv)) (circular-distance h ch))))]
      (some-> (seq colors) (->> (sort-by pick)) ffirst))))

;; ---------------------------------------------------------------------------
;; Styles

(defn- node-style
  "The color and line of a node from its style attributes. Original: c_e."
  [theme {:keys [fill stroke stroke-dasharray]}]
  (let [color (nearest-color theme (or fill stroke) nil)
        no-fill? (when fill (boolean (transparent? fill)))
        deco (cond stroke-dasharray :dashes
                   (and fill no-fill?) :outline
                   (and fill (or (nil? stroke) (= fill stroke))) :fill
                   stroke :outline)]
    (cond-> {}
      color (assoc :color color)
      deco (assoc :deco deco)
      fill (assoc :no-fill? no-fill?))))

(defn- link-style
  "The color and line of a connector from its style. Original: the stroke of d_e."
  [theme {:keys [stroke stroke-dasharray]}]
  (let [color (nearest-color theme stroke nil)]
    (cond-> {}
      color (assoc :color color)
      stroke-dasharray (assoc :deco :dashes))))

(defn- node-styles
  "{id style}: the classes a node has, then the style lines. Original: B5e (i5e, l5e)."
  [{:keys [nodes class-defs class-assign node-styles]}]
  (let [classes (reduce (fn [m [id c]] (update m id (fnil conj []) c))
                        (into {} (map (fn [[id n]] [id (vec (:classes n))])) nodes)
                        class-assign)
        base (into {} (map (fn [[id cs]] [id (reduce #(merge %1 (get class-defs %2)) {} cs)])) classes)]
    (reduce (fn [m [ids style]] (reduce #(update %1 %2 merge style) m ids)) base node-styles)))

(defn- edge-styles
  "The style of each edge, by index: linkStyle default for all, then by index."
  [{:keys [edges link-styles]}]
  (reduce (fn [styles [targets style]]
            (reduce (fn [styles t]
                      (if (= "default" t)
                        (mapv #(merge % style) styles)
                        (let [i (js/parseInt t)]
                          (if (and (not (js/isNaN i)) (< -1 i (count styles))) (update styles i merge style) styles))))
                    styles targets))
          (vec (repeat (count edges) {})) link-styles))

;; ---------------------------------------------------------------------------
;; The objects

(def ^:private gap 48)

(defn- shape-object
  "A shape object for a node (or subgraph), its top left at `at`."
  [db file-id {:keys [id text shape-type angle]} style at]
  (let [o (movable-add/new-object db {:type :shape :shape-type (or shape-type :rect)} file-id)]
    (-> o
        (assoc-in [:data :content] (movable-add/block (or text id)))
        (update-in [:data :rect] merge at)
        (update :data dissoc :ideal-size)
        (cond-> angle (assoc-in [:data :angle] angle))
        (update-in [:data :style] merge style))))

(defn- edge-object
  "The connector of `edge` between objects `from` and `to`."
  [db vk edge style from to]
  (let [center (fn [o] (let [{:keys [x y width height]} (get-in o [:data :rect])] {:x (+ x (/ width 2)) :y (+ y (/ height 2))}))
        c (connector-add/preview db vk {:id (random-uuid)
                                        :connector-type :elbow
                                        :from (connector-add/end (center from) from)
                                        :to (connector-add/end (center to) to)})
        {:keys [text from-end to-end line-style]} edge
        deco (case line-style :dashes :dashes :fill :fill :invisible :hide :outline)]
    (-> c
        ;; The layout puts the ends where its routes leave and enter the nodes.
        (update :data dissoc :from-rel :to-rel :text-anchor)
        (assoc-in [:data :to-endpoint] (or to-end :arrow))
        (cond-> from-end (assoc-in [:data :from-endpoint] from-end)
                text (assoc-in [:data :content] (movable-add/block text))
                deco (assoc-in [:data :style :deco] deco))
        (update-in [:data :style] merge style))))

(defn- grid-position
  "Where node `i` of `n` starts: a square grid centered on `center`, which the layout rearranges."
  [i n center {:keys [width height]}]
  (let [cols (js/Math.ceil (js/Math.sqrt n))
        rows (js/Math.ceil (/ n cols))
        w (+ width gap) h (+ height gap)]
    {:x (js/Math.round (+ (- (:x center) (/ (* cols w) 2)) (* w (mod i cols))))
     :y (js/Math.round (+ (- (:y center) (/ (* rows h) 2)) (* h (quot i cols))))}))

(defn- label-size
  "Edge `e` sized for its label `lines`: the text measured at the default size
  with the connector label's padding of 8 by 4 (mL, h_e)."
  [e lines]
  (assoc e :width (+ 8 (reduce max 0 (map #(text-layout/measure % 18) lines)))
           :height (+ 4 (* (count lines) (text-layout/line-height 18)))))

(defn paste-flowchart
  "Adds the flowchart `graph` (board.mermaid.parse) to the board of `vk`, laid
  out around `center`, and selects it: db, nil when the graph is empty.
  Original: M4f."
  [db {:keys [file-id] :as vk} graph center]
  (let [theme (flow/sub db :theme.state/theme file-id)
        {:keys [nodes order edges subgraphs subgraph-order direction]} graph
        styles (node-styles graph)
        n (count order)
        containers (into {} (map (fn [id]
                                   (let [sg (get subgraphs id)]
                                     [id (-> (shape-object db file-id sg {:color :silver :deco :outline :vertical-align :top}
                                                           (merge center {:width 240 :height 96}))
                                             (assoc-in [:data :rect :width] 240))])))
                         subgraph-order)
        containers (into {} (map (fn [[id o]]
                                   (let [parent (get-in subgraphs [id :parent])]
                                     [id (cond-> o parent (assoc-in [:data :parent-object-id] (:item-id (get containers parent))))])))
                         containers)
        shapes (into {} (map-indexed (fn [i id]
                                       (let [node (get nodes id)
                                             o (shape-object db file-id node (node-style theme (get styles id))
                                                             (grid-position i n center {:width 192 :height 96}))
                                             o (cond-> o
                                                 (:subgraph node) (assoc-in [:data :parent-object-id] (:item-id (get containers (:subgraph node)))))]
                                         [id o])))
                       order)
        db (reduce (fn [db id] (object-add/add-object db (get containers id))) db subgraph-order)
        db (reduce (fn [db id] (object-add/add-object db (get shapes id))) db order)
        lookup (fn [db id] (get-in db [:items file-id :woc :items (:item-id (or (get shapes id) (get containers id)))]))
        estyles (edge-styles graph)
        [db connector-ids]
        (reduce (fn [[db ids] [edge style]]
                  (let [from (lookup db (:from edge)) to (lookup db (:to edge))]
                    (if (and from to)
                      (let [c (edge-object db vk edge (link-style theme style) from to)
                            db (object-add/add-object db c)
                            ;; Where its label goes is the layout's to say.
                            added (get-in db [:items file-id :woc :items (:item-id c)])
                            db (upd/update-object db (update added :data dissoc :text-anchor))]
                        [db (conj ids (:item-id c))])
                      [db ids])))
                [db []] (map vector edges estyles))
        object-ids (into (mapv :item-id (concat (vals containers) (vals shapes))) connector-ids)
        connector-index (zipmap connector-ids (range))
        order-index (into {} (map-indexed (fn [i id] [(:item-id (get shapes id)) i])) order)
        ;; ELK is given the nodes in the order they were written and the labels with
        ;; their padding (8 by 4, h_e). Original: k_e (o_e, p_e), m_e, h_e.
        tweak (fn tweak [graph]
                (-> graph
                    (update :children (fn [cs] (mapv (fn [c]
                                                       (cond-> c
                                                         (order-index (:item-id (:object c))) (assoc :index (order-index (:item-id (:object c))))
                                                         (:children c) (update :children tweak)))
                                                     cs)))
                    (update :edges (fn [es] (->> es (sort-by #(get connector-index (:item-id (:connector %)) 0)) (mapv (fn [e] (cond-> e (seq (:label e)) (label-size (:label e))))))))))
        db (layout/layout-objects db file-id object-ids
                                  (case (or direction :td) :td :orientation/td :bt :orientation/bt :lr :orientation/lr :rl :orientation/rl)
                                  :center center :tweak tweak
                                  :snap (when-not (flow/sub db :board.grid.state/hide-grid? vk) 12))]
    (-> (selection/set-selected-object-ids (selection/unselect-objects db vk) vk (set object-ids))
        (undo/reg-checkpoint :operation :undo/paste-mermaid))))

(defn flowchart-text?
  "Whether `text` starts like a flowchart: graph or flowchart, then a direction.
  Original: the test of amf (after its trim, Uka)."
  [text]
  (boolean (and (string? text) (re-find #"^(graph|flowchart) +(TD|TB|LR|RL|BT)" (str/trim text)))))

(defn paste
  "The board with the flowchart `text` pasted around `center`, nil when it is
  not one that has any node. Original: amf (the Mermaid flowchart branch) with M4f."
  [db vk text center]
  (when (flowchart-text? text)
    (when-let [graph (parse/parse text)]
      (paste-flowchart db vk graph center))))
