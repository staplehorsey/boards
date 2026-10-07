(ns board.clipboard.apps.miro
  "Pasting what Miro wrote on the clipboard (read by board.clipboard.apps.miro.read).
  Stickers are sticky notes, texts are texts, shapes are shapes of the nearest kind, frames
  (and documents, diagrams) are frames, groups are groups and lines are connectors between
  the objects they were drawn between; widgets inside a frame or group are placed in it.
  Their colors go to the theme's nearest (board.clipboard.apps.palette).
  A widget of a kind that has no object (a picture, a card) is a plain shape, as in the original.
  Grids and data tables are tables (board.clipboard.apps.table).
  The frames of a slide container are laid out in a row (DUf) and numbered.
  Original: DZf with sUf, gVf, tWf, AXf, WXf, HYf and their helpers (main.js:263904-264905)."
  (:require [board.clipboard.apps.annotation :as annotation]
            [board.clipboard.apps.build :as build]
            [board.clipboard.apps.miro.read :as read]
            [board.clipboard.apps.palette :as palette]
            [board.clipboard.apps.table :as table]
            [board.clipboard.data :as data]
            [board.connector.state.add :as connector-add]
            [board.movable.state.add :as movable-add]
            [board.object.model.move :as move-model]
            [board.simple-note.state :as simple-note]
            [board.text.state :as text-state]
            [clojure.string :as str]
            [geom.rect :as rect]
            [goog.string :as gstring]
            [theme.state]
            [uni.flow :as flow]))

;; ---------------------------------------------------------------------------
;; The widgets

(def read-clip
  "What a clipboard ({:text :html}) holds of Miro widgets, see board.clipboard.apps.miro.read."
  read/read-clip)

(defn- number-of? [x] (rect/finite-number? x))

(defn- first-map [& xs] (first (filter map? xs)))

(defn- widget-data [r] (or (:widgetData r) (:widget-data r) {}))

(defn- json
  "The widget's own data. Original: N0."
  [r]
  (let [j (:json (widget-data r))] (if (map? j) j {})))

(defn- type-of
  "The widget's type, in lower case. Original: O0."
  [r]
  (some-> (or (:type (widget-data r)) (:type r)) str str/lower-case))

(defn- key-of
  "The key a widget is known by: its index or id, else its place `i`. Original: GTf."
  [r i]
  (or (:widgetIndex r) (:widget-index r) (:id r) i))

(defn- aliases
  "Everything a widget is known by. Original: NTf."
  [r i]
  (set (remove nil? [(key-of r i) (:widgetIndex r) (:widget-index r) (:id r) (:initialId r)
                     (:widgetToken (widget-data r))])))

(defn- end-id
  "The index or id a line end or a widget is known by, nil for -1. Original: vWf."
  [m]
  (let [id (or (:widgetIndex m) (:widget-index m) (:id m))]
    (when-not (= -1 id) id)))

(defn- text-widgets
  "The text entry of the widget's schema. Original: FUf."
  [r]
  (let [a (get-in (json r) [:schema :data :texts])]
    (when (map? a)
      (or (:name a)
          (some (fn [[_ v]] (when (and (map? v) (string? (:text v))) v))
                (sort-by (comp str key) a))))))

(defn- style-of
  "The widget's style, over that of its schema's text. Original: HUf."
  [r]
  (let [s (:style (json r))
        t (let [x (text-widgets r)] (when (map? x) (:styles x)))]
    (merge (if (map? s) s {}) (if (map? t) t {}))))

(defn- text-of
  "The widget's text (HTML). Original: JUf."
  [r]
  (let [wd (widget-data r) j (json r)]
    (first (filter string? [(:text j) (:content j) (:title j)
                            (let [x (text-widgets r)] (when (map? x) (:text x)))
                            (get-in j [:line :captions 0 :text])
                            (:text wd) (:content wd) (:title wd)]))))

(defn- plain-text
  "The text of a frame's title (HTML, whose tags stay as written). Original: KUf."
  [html]
  (gstring/unescapeEntities (str/replace (or html "") "<" "&lt;")))

(defn- document-lines
  "How many lines the text of a document takes. Original: cUf, dUf."
  [r]
  (let [text (apply str (keep #(when (string? (:insert %)) (:insert %)) (:content (json r))))]
    (reduce + 1 (map #(max 1 (js/Math.ceil (/ (count %) 56))) (str/split-lines text)))))

(def ^:private corner-placed #{"structured_document" "diagram" "slidecontainer"})

(defn- placement
  "The rect of widget `r` (Miro places most by their middle), nil without a usable position
  and size. Original: sUf."
  [r]
  (let [wd (widget-data r) j (json r) type (type-of r)
        dflt (when (= "structured_document" type)
               {:width 800 :height (max 1120 (+ 64 (* 24 (document-lines r))))})
        pos (first-map (get-in j [:_position :offsetPx]) (get-in j [:position :offsetPx]) (:position j) (:position wd)
                       (select-keys j [:x :y]))
        size (first-map (get-in j [:_size :sizePx]) (:_size j) (:size j) (:size wd))
        w (or (:width size) (:width j) (:width wd) (:width dflt))
        h (or (:height size) (:height j) (:height wd) (:height dflt))
        x (or (:x pos) (:left pos))
        y (or (:y pos) (:top pos))
        scale (or (:scale j) (:scale wd) 1)
        sx (if (map? scale) (or (:x scale) (:scale scale) 1) scale)
        sy (if (map? scale) (or (:y scale) (:scale scale) sx) scale)]
    (when (every? number-of? [x y w h sx sy])
      (let [w (* w sx)
            h (* (if (= "sticker" type) (- h 29) h) sy)
            corner? (contains? corner-placed type)]
        (when (and (pos? w) (pos? h))
          {:x (if corner? x (- x (/ w 2))) :y (if corner? y (- y (/ h 2))) :width w :height h})))))

(def ^:private text-aligns {"l" :left "left" :left "r" :right "right" :right "c" :center "center" :center "justify" :justify})

(defn- text-align [a] (get text-aligns (some-> a name str/lower-case)))

(def ^:private vertical-aligns {"t" :top "top" :top "m" :center "middle" :center "center" :center "b" :bottom "bottom" :bottom})

(defn- vertical-align [a] (get vertical-aligns (some-> a str str/lower-case)))

;; ---------------------------------------------------------------------------
;; The objects

(defn- apply-widget
  "`object` with what every widget gives it: its angle, the alignment, size and content of its
  text, and its rect. Original: gVf."
  [object r]
  (let [j (json r) wd (widget-data r) st (style-of r)
        angle (or (get-in j [:rotation :rotation]) (get-in wd [:rotation :rotation]) (:rotation j) (:rotation wd) (:angle j) 0)
        align (text-align (or (:textAlign st) (:text-align st) (:ta st) (:textAlign j)))
        valign (vertical-align (or (:verticalAlign st) (:vertical-align st) (:tav st)))
        scale (let [s (or (get-in j [:scale :scale]) (:scale j) 1)] (if (number-of? s) s 1))
        px (some-> (or (:fontSize st) (:font-size st) (:fs st) (:st st)) (* scale))
        content (build/html-content (get-in object [:data :object-type]) (text-of r))
        size (build/font-size-key object px)
        box (placement r)]
    (cond-> object
      box (assoc-in [:data :rect] (rect/round-out box))
      (not box) (update :data dissoc :rect)
      (number-of? angle) (assoc-in [:data :angle] (bit-or angle 0))
      align (assoc-in [:data :style :text-align] align)
      valign (assoc-in [:data :style :vertical-align] valign)
      size (assoc-in [:data :style :font-size] size)
      content (assoc-in [:data :content] content))))

(def ^:private shape-types
  "The shape each of Miro's is drawn as. Original: iWf."
  (zipmap (str/split "diamond rounded_rectangle 3 cloud flowchart-merge 22 26 star 4 callouts-speech-bubble 8 flowchart-lean-left hexagon parallelogram flowchart-hard-disk flowchart-process flowchart-manual-operation 19 round_rectangle 17 trapezoid ellipse 5 24 triangle flowchart-terminator flowchart-decision 11 flowchart-note-curly-right rect cylinder circle rhombus rectangle callouts-callout 10 flowchart-note-curly-left 23 callouts-bracket" #" ")
          [:diamond :rect :rect :cloud :triangle :cloud :cylinder :star :ellipse :annotation :diamond :parallelogram :hexagon :parallelogram :cylinder :rect :trapezoid :trapezoid :rect :hexagon :trapezoid :ellipse :triangle :right-brace :triangle :pill :diamond :star :right-brace :rect :cylinder :ellipse :diamond :rect :annotation :parallelogram :left-brace :left-brace :annotation]))

(def ^:private shape-turns
  "How far a shape of Miro lies turned from the board's. Original: rWf."
  {"flowchart-hard-disk" 90 "flowchart-lean-left" 180 "flowchart-manual-operation" 180 "flowchart-merge" 180})

(defn- shape-kind
  "The kind of shape a widget is, in lower case. Original: kVf."
  [r]
  (let [j (json r)]
    (some-> (or (:shape j) (:shapeType j) (:shape-type j) (get-in j [:schema :id])) str str/lower-case)))

(defn- no-fill?
  "Whether the style leaves a shape without fill. Original: AVf."
  [st]
  (or (= -1 (:bc st))
      (= "transparent" (some-> (or (:fillColor st) (:backgroundColor st)) str str/lower-case))
      (and (number-of? (:fillOpacity st)) (zero? (:fillOpacity st)))))

(def ^:private dashes #{"dashed" "dotted" "dash"})

(defn- text-object [db file-id r]
  (-> (movable-add/new-object db {:type :text} file-id)
      (update :data dissoc :autosize)
      (apply-widget r)))

(defn- sticker-object [db file-id r]
  (let [o (-> (simple-note/new-note db file-id {})
              (update :data dissoc :autosize)
              (assoc-in [:data :style :show-author?] false)
              (apply-widget r))]
    (-> o
        (update-in [:data :ideal-size] merge (select-keys (get-in o [:data :rect]) [:width :height]))
        (assoc-in [:data :style :autosize-text?] true)
        (assoc-in [:data :style :text-align] :left)
        (assoc-in [:data :style :vertical-align] :top))))

(declare plain-shape-object)

(defn- annotation-object
  "An annotation (a callout) for shape widget `r`: its arrow where the widget's formula says, else beside
  the box. Original: tWf's :annotation case with RVf."
  [db file-id r]
  (let [o (-> (annotation/make db file-id) (apply-widget r))
        rect (get-in o [:data :rect])
        angle (get-in o [:data :angle] 0)
        j (json r)
        arrow (or (when rect (annotation/formula-arrow rect angle (get-in j [:schema :data :formulaValues]) (:size j)))
                  (some-> rect annotation/default-arrow))]
    (if arrow (annotation/pointing o arrow) o)))

(defn- shape-object [db file-id r]
  (if (= :annotation (get shape-types (shape-kind r)))
    (annotation-object db file-id r)
    (plain-shape-object db file-id r)))

(defn- plain-shape-object [db file-id r]
  (let [kind (shape-kind r)
        shape (get shape-types kind :rect)
        st (style-of r)
        o (-> (movable-add/new-unstyled-object db {:type :shape :shape-type shape} file-id)
              (update :data dissoc :ideal-size)
              (apply-widget r))
        dashed? (contains? dashes (some-> (or (:borderStyle st) (:lineStyle st)) str str/lower-case))
        o (if (no-fill? st)
            (-> o (assoc-in [:data :style :deco] (if dashed? :dashes :outline)) (assoc-in [:data :style :no-fill?] true))
            (-> o (assoc-in [:data :style :deco] :fill) (update-in [:data :style] dissoc :no-fill?)))]
    (if-let [turn (get shape-turns kind)]
      (assoc-in o [:data :angle] (mod (+ (get-in o [:data :angle] 0) turn) 360))
      o)))

(defn- frame-object
  "A frame named by the widget's text; `props` and `style` over a plain frame's. Original: cWf
  and the cases of tWf."
  [db file-id r props title]
  (-> (movable-add/new-unstyled-object db {:type :frame} file-id)
      (update :data #(-> % (dissoc :section :clip-content :style) (merge props)))
      (apply-widget r)
      (assoc-in [:data :content] nil)
      (assoc-in [:data :text] title)))

(defn- group-object [file-id r]
  (-> (build/group-object file-id nil)
      (update :data dissoc :rect)
      (apply-widget r)))

(defn- widget-object
  "The object for widget `r` of its type, nil for a type that has none. Original: tWf."
  [db file-id r]
  (let [type (type-of r)]
    (when (and (placement r) (not (contains? #{"tags" "tag" "line"} type)))
      (case type
        "text" (text-object db file-id r)
        "sticker" (sticker-object db file-id r)
        ("shape" "stencil") (shape-object db file-id r)
        "frame" (frame-object db file-id r {:frame-type :plain :style {:color :white :deco :fill}} (plain-text (text-of r)))
        ("diagram" "slidecontainer") (frame-object db file-id r {:section true :clip-content false :style {:color :light-gray :deco :fill}}
                                                   (plain-text (text-of r)))
        "structured_document" (frame-object db file-id r {:frame-type :plain :style {:color :white :deco :fill} :clip-content false} "")
        "group" (group-object file-id r)
        ("grid" "grid_text") nil
        (-> (movable-add/new-unstyled-object db {:type :shape :shape-type :rect} file-id)
            (update :data dissoc :ideal-size)
            (apply-widget r))))))

;; ---------------------------------------------------------------------------
;; Documents

(defn- document-leaf [text attrs]
  (let [marks (cond-> []
                (:link attrs) (conj [:a {:href (:link attrs)}])
                (:strike attrs) (conj :s)
                (:underline attrs) (conj :u)
                (:italic attrs) (conj :i)
                (:bold attrs) (conj :b))]
    {:text text :marks marks}))

(defn- document-block
  "The block of a line of a document made of `leaves`. Original: SUf."
  [leaves attrs]
  (let [tag (cond (= "bullet" (:list attrs)) :ul (= "ordered" (:list attrs)) :ol
                  (= 1 (:header attrs)) :h1 (= 2 (:header attrs)) :h2 (= 3 (:header attrs)) :h3 :else :p)
        indent (when (and (#{:ul :ol} tag) (pos? (or (:indent attrs) 0))) (:indent attrs))]
    (cond-> {:tag tag :leaves leaves} indent (assoc :indent indent))))

(defn- document-content
  "The content of the text of a document widget: the lines of its ops (an insert and the
  attributes it has), nil when it has none. Original: XUf."
  [r]
  (let [{:keys [blocks line]}
        (reduce (fn [acc {:keys [insert attributes]}]
                  (if-not (string? insert)
                    acc
                    (let [pieces (str/split insert #"\n" -1)
                          last-i (dec (count pieces))]
                      (reduce (fn [acc [i piece]]
                                (let [acc (cond-> acc (not (str/blank? piece)) (update :line conj (document-leaf piece attributes)))]
                                  (if (< i last-i)
                                    (-> acc (update :blocks conj (document-block (:line acc) attributes)) (assoc :line []))
                                    acc)))
                              acc (map-indexed vector pieces)))))
                {:blocks [] :line []} (:content (json r)))
        blocks (cond-> blocks (seq line) (conj (document-block line {})))]
    (when (seq blocks) (data/blocks->content blocks))))

(defn- document-entry
  "The entry of the text inside the frame of document widget `r` (the `i`th). Original: DZf's
  structured-document-text."
  [db file-id r i key frame]
  (let [j (json r)
        {:keys [width height]} (get-in frame [:data :rect])
        scale (let [s (or (get-in j [:scale :scale]) 1)] (if (number-of? s) s 1))
        x (* 60 scale)
        y (+ (* 80 scale) (if (:workflowData j) (* 60 scale) 0))
        box (rect/round-out {:x x :y y :width (- width (* 2 x)) :height (- height y (* 80 scale))})]
    {:key [:structured-document-text i]
     :record {:widgetData {:type "text" :json {:_parent {:index key}}}}
     :object (-> (movable-add/new-object db {:type :text} file-id)
                 (update :data dissoc :autosize)
                 (assoc-in [:data :rect] box)
                 (assoc-in [:data :style :text-align] :left)
                 (assoc-in [:data :style :vertical-align] :top)
                 (cond-> (document-content r) (assoc-in [:data :content] (document-content r)))
                 (assoc-in [:data :parent-object-id] (:item-id frame)))}))

;; ---------------------------------------------------------------------------
;; Lines

(defn- relative-end
  "Where a line end lies on the widget it is attached to, as {:rx :ry} of its size. Original: HWf."
  [m]
  (let [a (first-map (:normalizedPosition m) (:normalized-position m) (:position m) (when (end-id m) (:point m)) m)
        x (or (:x a) (:rx a)) y (or (:y a) (:ry a))]
    (when (and (number-of? x) (number-of? y))
      {:rx (min 1 (max 0 x)) :ry (min 1 (max 0 y))})))

(defn- absolute-end
  "Where a line end lies on the board, when it says. Original: QWf."
  [m]
  (let [a (first-map (:offsetPx m) (:offset-px m) (:absolutePosition m) (when-not (end-id m) (:point m)))]
    (when (and (number-of? (:x a)) (number-of? (:y a)))
      (select-keys a [:x :y]))))

(defn- cap [value]
  (when-not (contains? #{nil 0 "none" "plain" "0"} value) :arrow))

(defn- point? [p] (and (map? p) (number-of? (:x p)) (number-of? (:y p))))

(defn- line-object
  "A connector for line widget `r` between the objects it joins (`ids`: alias -> item id,
  `objects`: item id -> object), nil when an end has no place. Original: AXf."
  [db vk r ids objects]
  (let [g (json r)
        a (first-map (:primary g) (:start g) (:from g))
        b (first-map (:secondary g) (:end g) (:to g))
        from-id (get ids (end-id a)) to-id (get ids (end-id b))
        from-obj (get objects from-id) to-obj (get objects to-id)
        from-rel (relative-end a) to-rel (relative-end b)
        at (fn [rel o] (let [{:keys [x y width height]} (get-in o [:data :rect])]
                         {:x (+ x (* (:rx rel) width)) :y (+ y (* (:ry rel) height))}))
        from-pos (or (absolute-end a) (when (and from-obj from-rel) (at from-rel from-obj)))
        to-pos (or (absolute-end b) (when (and to-obj to-rel) (at to-rel to-obj)))]
    (when (and from-pos to-pos (or (nil? (end-id a)) from-id) (or (nil? (end-id b)) to-id))
      (let [st (style-of r)
            curved? (= 2 (:lt st))
            points (when curved? (filterv point? (:points g)))
            elbow? (or (= 1 (:lt st)) (= "elbow" (some-> (or (:lineType st) (:type st)) str str/lower-case)))
            start-cap (some #(when (contains? st %) %) [:startCap :fromEndpoint :a_start])
            end-cap (some #(when (contains? st %) %) [:endCap :toEndpoint :a_end])
            anchor (get-in g [:line :captions 0 :position :x])
            c (connector-add/preview db vk {:id (random-uuid)
                                            :connector-type (if elbow? :elbow :straight)
                                            :from (cond-> (connector-add/end from-pos from-obj) from-rel (assoc :rel from-rel))
                                            :to (cond-> (connector-add/end to-pos to-obj) to-rel (assoc :rel to-rel))})
            content (build/html-content :connector (text-of r))]
        (cond-> c
          (not curved?) (update :data dissoc :rect)
          curved? (assoc-in [:data :rect] (build/points-rect (concat [from-pos to-pos] points)))
          (seq points) (assoc-in [:data :points] points)
          start-cap (assoc-in [:data :from-endpoint] (cap (get st start-cap)))
          end-cap (assoc-in [:data :to-endpoint] (cap (get st end-cap)))
          (contains? dashes (some-> (:lineStyle st) str str/lower-case)) (assoc-in [:data :style :deco] :dashes)
          (number-of? anchor) (assoc-in [:data :text-anchor] {:rel anchor})
          content (assoc-in [:data :content] content))))))

;; ---------------------------------------------------------------------------
;; In frames and groups

(defn- parent-reference
  "The key of the widget `r` lies in and whether its position is relative to that, nil for none.
  Original: NXf, BXf, DXf."
  [r]
  (let [j (json r)]
    (if (contains? j :_parent)
      (let [p (:_parent j)
            k (if (map? p) (or (:index p) (end-id p) (:initialId p) (:widgetToken p) (:token p)) p)]
        (when k
          {:key k
           :local? (if (= "line" (type-of r))
                     (not (some end-id [(first-map (:primary j) (:start j) (:from j)) (first-map (:secondary j) (:end j) (:to j))]))
                     (not= "slide_container_widget" (some-> (get-in j [:_position :containerType]) str str/lower-case)))}))
      (when-let [k (or (:parentWidgetIndex j) (:parent-widget-index j) (:groupId j) (:group-id j) (:frameId j) (:frame-id j))]
        {:key k :local? false}))))

(defn- members-of
  "{key of a member -> key of the group or frame that lists it}. Original: QXf."
  [records]
  (reduce (fn [m [i r]]
            (if (contains? #{"group" "frame"} (type-of r))
              (let [k (key-of r i)]
                (reduce (fn [m child] (assoc m (if (map? child) (end-id child) child) k))
                        m (or (:children (json r)) (:childWidgetIndexes (json r)))))
              m))
          {} (map-indexed vector records)))

(defn- place-in-parents
  "`entries` ({:key :record :object}) with the objects put in the frame or group they were
  drawn in, and moved by its position when theirs is relative to it. Original: WXf with UXf."
  [entries ids records]
  (let [listed (members-of records)
        by-id (into {} (map (juxt (comp :item-id :object) :object)) entries)
        links (into {} (keep (fn [{:keys [key record object]}]
                               (let [p (parent-reference record)
                                     pid (get ids (or (:key p) (get listed key)))]
                                 (when pid [(:item-id object) {:parent-id pid :local? (boolean (:local? p))}]))))
                    entries)
        up (into {} (map (fn [[id l]] [id (:parent-id l)])) links)
        cycle? (fn [id parent]
                 (loop [seen #{id} p parent]
                   (cond (nil? p) false (contains? seen p) true :else (recur (conj seen p) (get up p)))))
        parents (into {} (filter (fn [[id p]]
                                   (and (contains? #{:group :frame} (get-in by-id [p :data :object-type]))
                                        (not (cycle? id p)))))
                      up)
        local? (into #{} (keep (fn [[id l]] (when (and (:local? l) (get parents id)) id))) links)
        resolved (atom {})
        resolve (fn resolve [id path]
                  (or (get @resolved id)
                      (let [o (get by-id id)
                            p (get parents id)
                            parent (when (and p (not (contains? path p))) (resolve p (conj path id)))
                            at (some-> parent (get-in [:data :rect]))
                            o (if (and (local? id) at) (move-model/translate-object o at) o)]
                        (swap! resolved assoc id o)
                        o)))]
    (mapv (fn [e]
            (let [id (get-in e [:object :item-id])
                  o (resolve id #{})]
              (assoc e :object (if-let [p (get parents id)]
                                 (assoc-in o [:data :parent-object-id] p)
                                 o))))
          entries)))

;; ---------------------------------------------------------------------------
;; Colors

(defn- css-of
  "The CSS color of a Miro color: a number or a hex string, nil for anything else. Original: aYf."
  [c]
  (cond (and (number? c) (integer? c) (<= 0 c 16777215)) (str "#" (.padStart (.toString c 16) 6 "0"))
        (string? c) (let [c (str/trim c)] (when (re-find #"(?i)^#[0-9a-f]{3}(?:[0-9a-f]{3})?$" c) c))))

(defn- ink-color
  "The color a widget is drawn with: a text's, a line's, the fill of the rest (its border when
  it has no fill). Original: BYf."
  [r]
  (let [st (style-of r)]
    (css-of
     (case (type-of r)
       "text" (or (:color st) (:textColor st) (:tc st))
       "line" (or (:color st) (:lineColor st) (:borderColor st) (:lc st) (:brc st))
       (if (no-fill? st)
         (or (:borderColor st) (:lineColor st) (:color st) (:brc st))
         (or (:fillColor st) (:backgroundColor st) (:color st) (:sbc st) (:bc st) (:borderColor st)))))))

(defn- fill-color
  "A shape's fill. Original: CYf."
  [r]
  (let [st (style-of r)]
    (css-of (if (= "sticker" (type-of r))
              (or (:sbc st) (:fillColor st) (:backgroundColor st))
              (or (:bc st) (:fillColor st) (:backgroundColor st))))))

(defn- colored
  "`object` of widget `r` in the color of the theme nearest what the widget is drawn with.
  Original: HYf."
  [theme object r]
  (let [type (type-of r)
        shape? (contains? #{"shape" "stencil"} type)
        open? (and shape? (no-fill? (style-of r)))
        css (if (and shape? (not open?)) (or (fill-color r) (ink-color r)) (ink-color r))
        own (when css (palette/match theme css [:own]))
        found (when css
                (cond open? (assoc own :deco :outline :no-fill? true)
                      shape? (palette/shape-style theme css)
                      (= "sticker" type) (palette/sticker-style theme css)
                      :else own))]
    (cond-> object
      (:key found) (assoc-in [:data :style :color] (:key found))
      (:deco found) (assoc-in [:data :style :deco] (:deco found))
      (:no-fill? found) (assoc-in [:data :style :no-fill?] true))))

;; ---------------------------------------------------------------------------
;; Slides

(defn- slide-parent-key
  "The key of what the frame `r` is in. Original: vUf."
  [r]
  (let [p (:_parent (json r))]
    (if (map? p) (or (:index p) (:id p) (:initialId p) (:widgetToken p) (:token p)) p)))

(defn- slide-size
  "The size of the slide frame `r`, nil without a usable one. Original: wUf."
  [r]
  (let [{:keys [width height]} (:size (json r))
        k (let [k (get-in (json r) [:scale :scale])] (if (and (number-of? k) (pos? k)) k 1))]
    (when (and (number-of? width) (number-of? height) (pos? width) (pos? height))
      {:width (* width k) :height (* height k)})))

(defn- with-json [r j]
  (cond (contains? r :widgetData) (assoc-in r [:widgetData :json] j)
        (contains? r :widget-data) (assoc-in r [:widget-data :json] j)
        :else r))

(defn- slide-order
  "How a slide frame is ordered among those of its container: by its lane's position. Original: CUf."
  [container r]
  (let [p (:_position (json r))
        lanes (:lanes (json container))]
    (or (:stringIndex p)
        (when-let [ref (:refId p)] (:position (or (get lanes ref) (get lanes (keyword ref)))))
        "")))

(defn- slide-layout
  "{:records :slide-ranks} of `records` with the frames of each slide container laid in a row in the
  order of their lanes, the container made to hold them, and the number each frame has in its slides
  (by the index of its record). Original: DUf with CUf."
  [records]
  (reduce
   (fn [{:keys [records] :as acc} [ci container]]
     (let [container (get records ci)
           keys (aliases container ci)
           {qx :x qy :y} (get-in (json container) [:_position :offsetPx])
           frames (->> (keep-indexed (fn [i r]
                                       (when (and (= "frame" (type-of r)) (contains? keys (slide-parent-key r)))
                                         (when-let [size (slide-size r)] {:idx i :record r :size size})))
                                     records)
                       (sort-by (fn [{:keys [idx record]}] [(slide-order container record) idx])))]
       (if (and (seq frames) (number-of? qx) (number-of? qy))
         (let [gap (* 0.2 (reduce max (map (comp :height :size) frames)))
               top (+ qy gap)
               [records x ranks]
               (reduce (fn [[records x ranks] [k {:keys [idx record size]}]]
                         [(assoc records idx (with-json record (assoc-in (json record) [:_position :offsetPx]
                                                                         {:x (+ x (/ (:width size) 2)) :y (+ top (/ (:height size) 2))})))
                          (+ x (:width size) gap)
                          (assoc ranks idx (inc k))])
                       [records (+ qx gap) (:slide-ranks acc)] (map-indexed vector frames))
               scale (let [k (get-in (json container) [:scale :scale])] (if (and (number-of? k) (pos? k)) k 1))]
           {:records (assoc records ci (with-json container (assoc (json container) :size {:width (/ (- x qx) scale)
                                                                                           :height (/ (+ (* 2 gap) (reduce max (map (comp :height :size) frames))) scale)})))
            :slide-ranks ranks})
         (assoc acc :records records))))
   {:records records :slide-ranks {}}
   (keep-indexed (fn [i r] (when (= "slidecontainer" (type-of r)) [i r])) records)))

;; ---------------------------------------------------------------------------
;; Tables

(defn- lookup
  "What `m` holds for `k`, by its text or as a keyword. Original: JYf."
  [m k]
  (let [k (if (keyword? k) (name k) (str k))]
    (or (get m k) (get m (keyword k)))))

(defn- grid-widths
  "How wide each column of a table of `total` is, as the columns `sizes` say, the whole of them 45 a
  column at least. Original: pzf."
  [total sizes]
  (let [n (count sizes)
        width (max (* n 45) (- total (* (inc n) 2)))
        sum (reduce + sizes)]
    (if (pos? sum)
      (mapv #(* (/ % sum) width) sizes)
      (vec (repeat n (/ width n))))))

(defn- grid-entry
  "{:key :record :object :items} of grid widget `r` (number `i` of `records`): a table of its columns and
  rows, the cells' text in the grid_text widgets that lie in it. Original: pZf."
  [db file-id theme records i r]
  (let [{:keys [columnsOrder columns rowsOrder style cellStyles]} (:gridRoot (json r))
        rect (placement r)
        key (key-of r i)]
    (when (and rect (seq columnsOrder) (seq rowsOrder) (<= (* (count columnsOrder) (count rowsOrder)) 2000))
      (let [texts (into {} (keep (fn [x]
                                   (let [p (:_position (json x))]
                                     (when (and (= "grid_text" (type-of x)) (= key (:key (parent-reference x)))
                                                (string? (:column p)) (string? (:row p)))
                                       [[(:column p) (:row p)] x]))))
                        records)
            sizes (mapv (fn [c] (let [s (:size (lookup columns c))] (if (and (number-of? s) (pos? s)) s 0))) columnsOrder)
            {:keys [object items]}
            (table/make db file-id rect (grid-widths (:width rect) sizes)
                        {:head-style {:deco :hide :color :white} :table-style {:deco :outline}}
                        rowsOrder
                        (fn [row-key _ _ ci _]
                          (let [col-key (nth columnsOrder ci)]
                            (table/cell theme (some-> (get texts [col-key row-key]) json :html table/blocks-of)
                                        (merge style (lookup (lookup cellStyles col-key) row-key))))))
            size (build/font-size-key object (if (number-of? (:fontSize style)) (:fontSize style) 14))]
        {:key key :record r :items items
         :object (cond-> object size (text-state/set-font-size size))}))))

(defn- style-text
  "The value of the CSS property `prop` in the style attribute of `element`, nil without it. Original: tZf."
  [^js element prop]
  (second (re-find (js/RegExp. (str "(?:^|;)\\s*" prop "\\s*:\\s*([^;]+?)\\s*(?:;|$)") "i") (or (.getAttribute element "style") ""))))

(defn- cell-style
  "How the CSS of cell `td` says its text and background are. Original: uZf."
  [^js td]
  (let [weight (some-> (style-text td "font-weight") str/lower-case)
        decoration (style-text td "text-decoration")]
    {:backgroundColor (or (style-text td "background-color") (style-text td "background"))
     :textAlign (or (.getAttribute td "align") (style-text td "text-align"))
     :textBold (contains? #{"600" "bolder" "700" "bold" "900" "800"} weight)
     :textItalic (contains? #{"oblique" "italic"} (some-> (style-text td "font-style") str/lower-case))
     :textStrike (boolean (some-> decoration (str/includes? "line-through")))
     :textHighlight (some? (style-text td "text-highlight"))}))

(defn- table-rows
  "The rows (their cell elements, th and td) of the HTML `table` element. Original: sZf, qZf."
  [^js table]
  (let [cells (fn [^js tr] (filterv #(#{"TD" "TH"} (.-tagName ^js %)) (array-seq (.-children tr))))
        trs (mapcat (fn [^js child]
                      (case (.-tagName child)
                        "TR" [child]
                        ("THEAD" "TBODY" "TFOOT") (filter #(= "TR" (.-tagName ^js %)) (array-seq (.-children child)))
                        nil))
                    (array-seq (.-children table)))]
    (mapv cells trs)))

(defn- cell-width
  "The width the cell element `td` says it has, in px. Original: wZf."
  [^js td]
  (when-let [w (or (.getAttribute td "width") (style-text td "width") (style-text td "min-width"))]
    (when-let [[_ n] (re-find #"^\s*([0-9]+(?:\.[0-9]+)?)(?:px)?\s*$" (str w))]
      (let [n (js/parseFloat n)] (when (pos? n) n)))))

(defn- data-table-entry
  "{:key :record :object :items} of data table widget `r` (number `i`): the first table of the HTML the
  clipboard holds, its columns as wide as their first cells say (180 where they don't) and in a rect
  around the widget's position. Original: yZf."
  [db file-id theme source-html i r]
  (when (string? source-html)
    (let [doc (.parseFromString (js/DOMParser.) source-html "text/html")
          ^js table (.querySelector doc "table")
          parsed (some-> (data/html-items source-html) (->> (filter #(= :table (:type %))) first :table))]
      (when (and table parsed)
        (let [elements (table-rows table)
              rows (:rows parsed)
              n-rows (count rows) n-cols (count (first rows))
              j (json r)
              scale (let [s (or (get-in j [:scale :scale]) 1)] (if (and (number-of? s) (pos? s)) s 1))
              {px :x py :y} (get-in j [:_position :offsetPx])]
          (when (and (pos? n-rows) (pos? n-cols) (<= (* n-rows n-cols) 2000) (number-of? px) (number-of? py))
            (let [widths (mapv (fn [c] (* scale (or (some-> (get (first elements) c) cell-width) 180))) (range n-cols))
                  w (+ (reduce + widths) (* (inc n-cols) 2))
                  h (+ (* n-rows 36) (* (inc n-rows) 2))
                  {:keys [object items]}
                  (table/make db file-id {:x (- px (/ w 2)) :y (- py (/ h 2)) :width w :height h} widths
                              {:head-style {:deco (if (:header? parsed) :outline :hide)} :table-style {}}
                              rows
                              (fn [row ri _ ci _]
                                (let [{:keys [blocks align]} (get row ci)
                                      style (cond-> (if-let [td (get-in elements [ri ci])] (cell-style td) {})
                                              align (assoc :textAlign (name align)))]
                                  (table/cell theme (some-> blocks data/blocks->content not-empty) style))))]
              {:key (key-of r i) :record r :items items
               :object (text-state/set-font-size object :s)})))))))

;; ---------------------------------------------------------------------------
;; The conversion

(defn convert
  "The objects of the Miro widgets read from the clipboard (`read-clip`) for the board of `vk`:
  {:objects [object] :copy-id id}, nil when it holds none that can be made. Original: DZf."
  [db {:keys [file-id] :as vk} {:keys [payload fingerprint source-html]}]
  (try
    (let [{:keys [records slide-ranks]} (slide-layout (vec (get-in payload [:data :objects])))
          theme (flow/sub db :theme.state/theme file-id)
          entries (vec (keep-indexed (fn [i r]
                                       (when-let [o (if-let [rank (get slide-ranks i)]
                                                      (frame-object db file-id r {:section true :clip-content false :style {:color :white :deco :fill}} (str rank))
                                                      (widget-object db file-id r))]
                                         {:key (key-of r i) :record r :object o}))
                                     records))
          by-key (into {} (map (juxt :key identity)) entries)
          ids (into {} (mapcat (fn [[i r]]
                                 (when-let [e (get by-key (key-of r i))]
                                   (map (fn [k] [k (get-in e [:object :item-id])]) (aliases r i)))))
                    (map-indexed vector records))
          documents (vec (keep-indexed (fn [i r]
                                         (when (= "structured_document" (type-of r))
                                           (when-let [e (get by-key (key-of r i))]
                                             (document-entry db file-id r i (:key e) (:object e)))))
                                       records))
          tables (vec (concat (keep-indexed #(when (= "grid" (type-of %2)) (grid-entry db file-id theme records %1 %2)) records)
                              (keep-indexed #(when (= "data_table_widget" (type-of %2)) (data-table-entry db file-id theme source-html %1 %2)) records)))
          entries (into (into entries documents) (map #(dissoc % :items)) tables)
          objects (into {} (map (juxt (comp :item-id :object) :object)) entries)
          lines (vec (keep-indexed (fn [i r]
                                     (when (= "line" (type-of r))
                                       (when-let [o (line-object db vk r ids objects)]
                                         {:key (key-of r i) :record r :object o})))
                                   records))
          placed (place-in-parents (into entries lines) ids records)]
      (when (seq placed)
        {:objects (mapv (fn [{:keys [record object]}] (colored theme object record)) placed)
         :table-items (vec (mapcat :items tables))
         :copy-id [:miro file-id fingerprint]}))
    (catch :default e
      (js/console.warn "Failed to prepare Miro clipboard" e)
      {:error {:reason :conversion-failed}})))
