(ns board.clipboard.excalidraw
  "Pasting a drawing copied in Excalidraw: its JSON (`{\"type\": \"excalidraw/clipboard\",
  \"elements\": [...]}`) becomes board objects. The rectangles, diamonds and ellipses are
  shapes, their bound text the shape's text, loose text is a text object, arrows and
  two-point lines are connectors (joined to the shapes they were bound to), frames are
  frames and groups are groups. All of it is drawn at 90% and put in the middle of the view.
  Colors go to the theme's nearest (board.clipboard.apps.palette), sizes of text to the
  nearest size the object has.
  Original: board.clipboard.excalidraw (LBf with the normalizer lxf and its parts Jwf, Uwf,
  axf, ixf, the builders sBf, DBf, nBf and the helpers aBf, bBf, $Af, yBf, fzf; main.js:257581,
  258034-258795, 469273)."
  (:require ["/geom/unipath.js" :as unipath]
            [board.clipboard.apps.palette :as palette]
            [board.freehand.model :as freehand]
            [geom.paper :as paper]
            [board.connector.state.add :as connector-add]
            [board.movable.state.add :as movable-add]
            [board.object.render :as render]
            [board.placeholder.state :as placeholder]
            [board.text.layout :as text-layout]
            [board.text.state :as text-state]
            [clojure.string :as str]
            [theme.state]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(def ^:private scale 0.9)

(def ^:private header
  "What the copied text starts with. Original: DZb."
  #"^\s*\{\s*\"type\"\s*:\s*\"(excalidraw/clipboard|excalidraw-api/clipboard|excalidraw)\"")

(defn excalidraw?
  "Whether `text` is an Excalidraw clipboard. Original: FZb."
  [text]
  (and (string? text) (boolean (re-find header (subs text 0 (min 256 (count text)))))))

(def ^:private known-types
  #{"diamond" "arrow" "image" "freedraw" "magicframe" "embeddable" "ellipse" "stickynote" "text" "line"
    "iframe" "frame" "rectangle"})
(def ^:private container-types #{"diamond" "arrow" "ellipse" "stickynote" "rectangle"})
(def ^:private frame-types #{"magicframe" "frame"})

(def ^:private arrowhead-names
  {"dot" "circle" "crowfoot_one" "cardinality_one" "crowfoot_many" "cardinality_many"
   "crowfoot_one_or_many" "cardinality_one_or_many"})

(def ^:private endpoints
  "Excalidraw's arrowheads as the board's endpoints. Original: CBf."
  {"diamond" :diamond "bar" :one-one "circle_outline" :circle "cardinality_exactly_one" :one-one "arrow" :arrow
   "cardinality_zero_or_one" :zero-one "cardinality_one_or_many" :one-many "cardinality_one" :one-one
   "diamond_outline" :diamond "triangle" :arrow "triangle_outline" :arrow "cardinality_many" :one-many
   "circle" :circle "cardinality_zero_or_many" :zero-many})

;; ---------------------------------------------------------------------------
;; Reading

(defn- finite? [x] (and (number? x) (js/isFinite x)))

(defn- normalize-element
  "The element in the form the converter works on, nil when it is not one to convert.
  Original: Jwf, wwf."
  [el]
  (when (map? el)
    (let [type (if (= "draw" (:type el)) "line" (:type el))
          el (assoc el :type type)]
      (when (and (known-types type)
                 (not= true (:isDeleted el))
                 (finite? (:x el)) (finite? (:y el))
                 (if (#{"arrow" "freedraw" "line"} type)
                   (vector? (:points el))
                   (and (finite? (:width el)) (finite? (:height el)) (>= (:width el) 0) (>= (:height el) 0))))
        (cond-> el
          (and (= "text" type) (not (and (finite? (:fontSize el)) (pos? (:fontSize el))))) (assoc :fontSize 20)
          (and (= "arrow" type) (not (contains? el :endArrowhead))) (assoc :endArrowhead "arrow")
          (#{"arrow" "line"} type) (-> (update :startArrowhead #(get arrowhead-names % %))
                                       (update :endArrowhead #(get arrowhead-names % %))))))))

(defn parse
  "{:elements [...] :files {...}} of Excalidraw clipboard `text`, nil when it can't be read.
  Original: rwf."
  [text]
  (try
    (let [data (js->clj (js/JSON.parse text) :keywordize-keys true)]
      (when (and (map? data) (vector? (:elements data)))
        {:elements (vec (keep-indexed (fn [i el] (some-> (normalize-element el) (assoc ::z i))) (:elements data)))
         :files (when (map? (:files data)) (:files data))}))
    (catch :default _ nil)))

(defn- text-of
  "The text of a text element: its original text, else its text. Original: Lwf."
  [el]
  (cond (string? (:originalText el)) (:originalText el)
        (string? (:text el)) (:text el)
        :else ""))

(defn- unique-ids
  "The elements with ids of their own. Original: Qwf."
  [elements]
  (second
   (reduce (fn [[seen out] el]
             (let [id (if (or (not (string? (:id el))) (seen (:id el)))
                        (first (remove seen (iterate #(str % "'") (str "#" (::z el)))))
                        (:id el))]
               [(conj seen id) (conj out (assoc el :id id))]))
           [#{} []] elements)))

(defn- pair-bound-text
  "[container-id -> text element, ids of the text elements it took]: a text with a
  container takes its place in it, and a container takes a text bound to it that has
  no container of its own. Original: Uwf."
  [elements by-id]
  (let [by-container (reduce (fn [m el]
                               (let [cid (:containerId el)]
                                 (if (and (= "text" (:type el)) (string? cid)
                                          (container-types (:type (by-id cid)))
                                          (not (contains? m cid)))
                                   (assoc m cid el)
                                   m)))
                             {} elements)
        used (set (map :id (vals by-container)))
        [by-container used]
        (reduce (fn [[m used] el]
                  (if (and (container-types (:type el)) (not (contains? m (:id el))))
                    (if-let [t (some (fn [b] (let [t (by-id (:id b))]
                                               (when (and t (= "text" (:type t)) (nil? (:containerId t)) (not (used (:id t)))) t)))
                                     (when (vector? (:boundElements el)) (:boundElements el)))]
                      [(assoc m (:id el) t) (conj used (:id t))]
                      [m used])
                    [m used]))
                [by-container used] elements)]
    [by-container used]))

(defn- parent-ids-of
  "{element-id -> its parent id}: the innermost group it is in, else its frame; a group
  lies in the group around it, else in the frame. Original: axf."
  [elements by-id]
  (reduce (fn [m el]
              (let [groups (when-not (frame-types (:type el)) (vec (remove nil? (:groupIds el))))
                    frame (let [f (:frameId el)] (when (and (string? f) (frame-types (:type (by-id f)))) f))
                    m (assoc m (:id el) (or (first groups) frame))]
                (reduce (fn [m [g outer]] (if (contains? m g) m (assoc m g outer)))
                        m (map vector groups (concat (rest groups) [frame])))))
          {} elements))

;; ---------------------------------------------------------------------------
;; Geometry

(defn- round6 [v] (/ (js/Math.round (* v 1e6)) 1e6))

(defn- angle-of
  "The element's angle in degrees, a quarter turn at most away. Original: bBf."
  [el]
  (let [deg (* (/ 180 js/Math.PI) (if (finite? (:angle el)) (:angle el) 0))
        deg (mod deg 360)]
    (mod (* 90 (js/Math.round (/ deg 90))) 360)))

(defn- scaled-rect
  "The element's box at 90%, turned a quarter turn about its center when the element is."
  [el angle]
  (let [w (* scale (or (:width el) 0)) h (* scale (or (:height el) 0))
        x (* scale (:x el)) y (* scale (:y el))
        [w h x y] (if (#{90 270} angle)
                    [h w (+ x (/ (- w h) 2)) (+ y (/ (- h w) 2))]
                    [w h x y])]
    {:x (round6 x) :y (round6 y) :width (round6 w) :height (round6 h)}))

(defn- points-of
  "The points of an arrow or line as board points, 90% and turned about the first
  point's box center by the angle. Original: Owf."
  [el]
  (let [pts (keep (fn [p] (when (and (vector? p) (finite? (first p)) (finite? (second p)))
                            {:x (+ (:x el) (first p)) :y (+ (:y el) (second p))}))
                  (:points el))]
    (mapv (fn [p] {:x (* scale (:x p)) :y (* scale (:y p))}) pts)))

;; ---------------------------------------------------------------------------
;; Colors

(defn- css-color
  "The color as \"#rrggbb\", nil for none or transparent. Original: RAf."
  [c]
  (when (string? c)
    (let [c (str/trim c)]
      (if-let [[_ hex] (re-find #"^#([0-9a-fA-F]{3,4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$" c)]
        (let [hex (if (<= (count hex) 4) (apply str (mapcat (fn [ch] [ch ch]) hex)) hex)]
          (when-not (and (= 8 (count hex)) (= "00" (subs hex 6))) (str "#" (subs hex 0 6))))
        (when-not (#{"" "transparent"} (str/lower-case c)) c)))))

(defn- dashed? [el] (boolean (#{"dashed" "dotted"} (:strokeStyle el))))

(defn- shape-look
  "The color, line and fill of a shape from its colors: the fill's color (or the stroke's
  without a fill), outlined, dashed or filled. Original: fzf."
  [theme el]
  (let [fill (css-color (:backgroundColor el))
        stroke-width (:strokeWidth el)
        stroke (when-not (and (finite? stroke-width) (<= stroke-width 0)) (css-color (:strokeColor el)))
        stroke (when (and stroke (not= stroke fill)) stroke)]
    (cond
      stroke {:color (palette/nearest theme (or fill stroke) (if fill :fill :stroke))
              :deco (if (dashed? el) :dashes :outline)
              :no-fill? (nil? fill)}
      fill {:color (palette/nearest theme fill :fill) :deco :fill :no-fill? false}
      :else {})))

(defn- stroke-color
  "The theme color of the stroke, nil for none. Original: eBf."
  [theme el]
  (some->> (css-color (:strokeColor el)) (#(palette/nearest theme % :text))))

;; ---------------------------------------------------------------------------
;; Text

(def ^:private text-px
  "The pixel size of each text size. Original: oxb."
  {:xs 13 :s 15 :m 18 :l0 21 :l1 27 :l2 36 :l3 60 :l4 90 :l5 126 :l6 220 :l7 385 :l8 675})

(defn- font-size-key
  "The text size of `object` nearest to `px`, the larger on a tie. Original: ozf."
  [object px]
  (when (and (finite? px) (pos? px))
    (->> (map-indexed vector (text-state/supported-text-sizes object))
         (sort-by (fn [[i k]] [(js/Math.abs (- px (text-px k))) (- i)]))
         first second)))

(defn- text-content
  "The content of `text`: a block a line. Original: VAf."
  [text]
  (second (reduce (fn [[prev out] line]
                    (let [k (str-index/key-between prev nil)]
                      [k (assoc out (random-uuid) {:tag :p :idx k :content (if (seq line) [line] [])})]))
                  [nil {}] (str/split text #"\r?\n" -1))))

(def ^:private text-aligns {"left" :left "center" :center "right" :right})
(def ^:private vertical-aligns {"top" :top "middle" :center "bottom" :bottom})

(defn- with-text
  "`object` with the text of element `text-el` as its content, aligned and sized as
  the element was. Original: $Af."
  [object text-el]
  (let [size (font-size-key object (* scale (:fontSize text-el)))
        align (get text-aligns (:textAlign text-el) :left)
        valign (get vertical-aligns (:verticalAlign text-el))]
    (-> object
        (assoc-in [:data :content] (text-content (text-of text-el)))
        (assoc-in [:data :style :text-align] align)
        (cond-> valign (assoc-in [:data :style :vertical-align] valign)
                size (assoc-in [:data :style :font-size] size)))))

;; ---------------------------------------------------------------------------
;; Objects

(defn- shape-object
  "A shape for rectangle, diamond or ellipse `el`. Original: sBf's shape case."
  [db file-id theme el text-el]
  (let [angle (angle-of el)
        r (scaled-rect el angle)
        shape-type (case (:type el) "diamond" :diamond "ellipse" :ellipse :rect)
        {:keys [color deco no-fill?]} (shape-look theme el)
        o (movable-add/new-object db {:type :shape :shape-type shape-type} file-id)]
    (cond-> (-> o
                (update :data dissoc :ideal-size)
                (assoc-in [:data :rect] r)
                (assoc-in [:data :ideal-size] (select-keys r [:width :height]))
                (assoc-in [:data :angle] angle)
                (update-in [:data :style] #(cond-> % color (assoc :color color) deco (assoc :deco deco)))
                (update-in [:data :style] #(if (true? no-fill?) (assoc % :no-fill? true) (dissoc % :no-fill?))))
      text-el (with-text text-el))))

(defn- text-object
  "A text object for loose text element `el`. Original: sBf's text case."
  [db file-id theme el]
  (when-not (str/blank? (text-of el))
    (let [r (scaled-rect el 0)
          color (stroke-color theme el)
          o (movable-add/new-object db {:type :text} file-id)
          auto? (not= false (:autoResize el))
          o (-> o
                (assoc-in [:data :rect] r)
                (assoc-in [:data :ideal-size] (select-keys r [:width :height]))
                (assoc-in [:data :angle] 0)
                (cond-> (not auto?) (update :data dissoc :autosize))
                (with-text el)
                (cond-> color (assoc-in [:data :style :color] color)))]
    ;; (The renderer keeps a right or centered text where its box was.)
    o)))

(defn- frame-object
  "A frame for `el`, named as it was. Original: nBf."
  [db file-id theme el]
  (let [r (scaled-rect el 0)
        o (movable-add/new-object db {:type :frame} file-id)]
    (-> o
        (assoc-in [:data :rect] r)
        (assoc-in [:data :ideal-size] (select-keys r [:width :height]))
        (assoc-in [:data :angle] 0)
        (assoc-in [:data :clip-content] true)
        (assoc-in [:data :content] nil)
        (assoc-in [:data :text] (if (string? (:name el)) (:name el) ""))
        (assoc-in [:data :style] {:color (or (stroke-color theme el) :light-gray) :deco :outline}))))

(defn- group-object [file-id]
  {:item-id (random-uuid) :parent-id file-id :item-type :object
   :data {:object-type :group :v 91 :content nil :rect {:x 0 :y 0 :width 0 :height 0}}})

;; ---------------------------------------------------------------------------
;; Strokes

(defn- stroke-path
  "A paper path through board `pts`, smoothed through them when `smooth?`."
  [pts smooth? closed?]
  (let [^js path (unipath/Unipath.fromPoints (clj->js pts) (boolean closed?))
        ^js path (if smooth? (.smooth path #js {:type "catmull-rom"}) path)]
    (paper/path (mapv (fn [^js seg]
                        [[(.. seg -point -x) (.. seg -point -y)]
                         [(.. seg -handleIn -x) (.. seg -handleIn -y)]
                         [(.. seg -handleOut -x) (.. seg -handleOut -y)]])
                      (array-seq (.getSegments path 0)))
                closed?)))

(defn- stroke-object
  "A freehand stroke for freedraw element `el`, or a line of three points or more: a pen
  stroke of the stroke's color, filled (thick) when it is wide. Original: mBf, iBf, xzf."
  [db file-id theme el]
  (let [pts (points-of el)
        draw? (= "freedraw" (:type el))
        color (stroke-color theme el)]
    (when (and (>= (count pts) (if draw? 2 3)) (css-color (:strokeColor el)))
      (let [width (* scale (if draw?
                             (* (if (and (finite? (:strokeWidth el)) (pos? (:strokeWidth el))) (:strokeWidth el) 1)
                                (if (= "constant" (get-in el [:strokeOptions :variability])) 2.8 4.25))
                             (if (finite? (:strokeWidth el)) (:strokeWidth el) 2)))
            deco (if (> width 6) :fill :outline)
            smooth? (if draw? (> (count pts) 2) (some? (:roundness el)))
            path (stroke-path pts smooth? (and (not draw?) (true? (:polygon el))))
            segs (paper/segments-of path)
            style {:type :pen :deco deco}
            r (freehand/stroke-rect (freehand/bounds segs) (freehand/stroke-width style))]
        {:item-id (random-uuid) :parent-id file-id :item-type :object
         :data (cond-> {:object-type :freehand :style (cond-> style color (assoc :color color))
                        :path path :v 91 :content nil :angle 0
                        :rect r :ideal-size (select-keys r [:width :height])})}))))

;; ---------------------------------------------------------------------------
;; Arrows and lines

(defn- clamp [lo hi v] (max lo (min hi v)))

(defn- bound-end
  "How end `p` of an arrow lies on the object its `binding` names: the object and the
  point (clamped into its box), or just the point. Original: wBf."
  [p binding objects]
  (let [target (when (map? binding) (get objects (:elementId binding)))
        r (get-in target [:data :rect])]
    (if (and target r (not= :connector (get-in target [:data :object-type])))
      (let [{:keys [x y width height]} r]
        {:object target
         :pos {:x (clamp x (+ x width) (:x p)) :y (clamp y (+ y height) (:y p))}})
      {:pos p})))

(defn- connector-object
  "A connector for arrow or two-point line `el`, between the objects it was bound to.
  Original: DBf."
  [db vk theme el objects text-el]
  (let [pts (points-of el)]
    (when (>= (count pts) 2)
      (let [arrow? (= "arrow" (:type el))
            from (bound-end (first pts) (when arrow? (:startBinding el)) objects)
            to (bound-end (peek pts) (when arrow? (:endBinding el)) objects)
            c (connector-add/preview db vk {:id (random-uuid)
                                            :connector-type (if (true? (:elbowed el)) :elbow :straight)
                                            :from (connector-add/end (:pos from) (:object from))
                                            :to (connector-add/end (:pos to) (:object to))})
            color (stroke-color theme el)]
        (cond-> (-> c
                    (update :data dissoc :text-anchor)
                    (cond-> (and (not (true? (:elbowed el))) (> (count pts) 2))
                      (assoc-in [:data :points] (vec (rest (butlast pts)))))
                    (assoc-in [:data :from-endpoint] (get endpoints (:startArrowhead el)))
                    (assoc-in [:data :to-endpoint] (get endpoints (:endArrowhead el)))
                    (assoc-in [:data :style] {:color (or color :default)}))
          (dashed? el) (assoc-in [:data :style :deco] :dashes)
          text-el (-> (assoc-in [:data :content] (text-content (text-of text-el)))
                      (as-> o (if-let [k (font-size-key o (* scale (:fontSize text-el)))]
                                (assoc-in o [:data :style :font-size] k)
                                o))))))))

;; ---------------------------------------------------------------------------
;; The conversion

(defn convert
  "The objects of Excalidraw clipboard `text` for the board of `vk`:
  {:objects [object] :copy-id id}, nil when the text is not a drawing that can be
  converted. Original: LBf."
  [db {:keys [file-id] :as vk} text]
  (when-let [{:keys [elements]} (parse text)]
    (let [elements (unique-ids elements)
          by-id (into {} (map (juxt :id identity)) elements)
          [bound used] (pair-bound-text elements by-id)
          elements (remove #(contains? used (:id %)) elements)
          parent-ids (parent-ids-of elements by-id)
          theme (flow/sub db :theme.state/theme file-id)
          ;; The objects of the elements that aren't arrows, then the arrows between them.
          made (reduce (fn [m el]
                         (let [o (case (:type el)
                                   ("rectangle" "diamond" "ellipse") (shape-object db file-id theme el (get bound (:id el)))
                                   "text" (text-object db file-id theme el)
                                   ("frame" "magicframe") (frame-object db file-id theme el)
                                   ("freedraw" "line") (when-not (and (= "line" (:type el)) (= 2 (count (:points el))))
                                                         (stroke-object db file-id theme el))
                                   nil)]
                           (cond-> m o (assoc (:id el) o))))
                       {} elements)
          made (reduce (fn [m el]
                         (if (or (= "arrow" (:type el)) (and (= "line" (:type el)) (= 2 (count (:points el)))))
                           (if-let [o (connector-object db vk theme el m (get bound (:id el)))]
                             (assoc m (:id el) o)
                             m)
                           m))
                       made elements)
          group-ids (distinct (remove nil? (keep (fn [[_ p]] (when (and p (not (contains? by-id p))) p)) parent-ids)))
          groups (into {} (map (fn [g] [g (group-object file-id)])) group-ids)
          all (merge made groups)
          ;; The nearest ancestor that has an object.
          owner (fn owner [id]
                  (loop [p (get parent-ids id)]
                    (cond (nil? p) nil
                          (contains? all p) p
                          :else (recur (get parent-ids p)))))
          placed (into {} (map (fn [[id o]]
                                 (let [p (owner id)]
                                   [id (cond-> o p (assoc-in [:data :parent-object-id] (:item-id (get all p))))])))
                       all)
          ;; A group is as big as what it holds.
          children (group-by owner (keys all))
          rect-of (fn rect-of [id]
                    (let [o (get placed id)]
                      (if (= :group (get-in o [:data :object-type]))
                        (let [rs (keep rect-of (get children id))]
                          (when (seq rs)
                            (let [x0 (apply min (map :x rs)) y0 (apply min (map :y rs))
                                  x1 (apply max (map #(+ (:x %) (:width %)) rs)) y1 (apply max (map #(+ (:y %) (:height %)) rs))]
                              {:x x0 :y y0 :width (- x1 x0) :height (- y1 y0)})))
                        (get-in o [:data :rect]))))
          placed (reduce (fn [m id]
                           (if (= :group (get-in (get m id) [:data :object-type]))
                             (if-let [r (rect-of id)] (assoc-in m [id :data :rect] r) (dissoc m id))
                             m))
                         placed (keys placed))
          ;; In the order of the elements; groups where their first member is.
          order (distinct (mapcat (fn [el] (concat (reverse (take-while some? (iterate #(get parent-ids %) (get parent-ids (:id el))))) [(:id el)]))
                                  elements))
          ordered (keep placed order)]
      (when (seq ordered)
        {:objects (vec ordered) :copy-id (str (random-uuid))}))))
