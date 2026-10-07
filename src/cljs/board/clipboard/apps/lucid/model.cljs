(ns board.clipboard.apps.lucid.model
  "What Lucidchart's objects are: the nodes of a chart (blocks, lines, groups) with their
  rects in board units (Lucid's times 0.8), the group each is in, or the container it lies
  in, in the order they are made in (a parent before what it holds, by z).
  Original: board.clipboard.lucid.normalize (jGf, UFf, nIf, rGf, uIf with their helpers;
  main.js:260100-261185, 469760)."
  (:require [board.clipboard.apps.lucid.read :as read]
            [clojure.string :as str]
            [geom.rect :as rect]))

(def scale
  "How much smaller the board's units are than Lucid's. Original: q0."
  0.8)

(def ^:private reject read/reject!)

(def ^:private finite? rect/finite-number?)

(defn- sane? [x] (and (finite? x) (<= (js/Math.abs x) 1e7)))

(defn point
  "The board point of a Lucid point {:x :y}, nil without both. Original: yFf."
  [p]
  (when (map? p)
    (let [{:keys [x y]} p]
      (when (and (finite? x) (finite? y))
        (let [s {:x (* x scale) :y (* y scale)}]
          (when (and (sane? (:x s)) (sane? (:y s))) s))))))

(defn- placement
  "{:rect :angle} of the BoundingBox and Rotation (radians) of `props`, nil when it has none.
  Original: UFf."
  [props]
  (let [{:keys [x y w h]} (:BoundingBox props)
        rotation (:Rotation props)]
    (when (and (every? finite? [x y w h]) (<= 0 w 1e6) (<= 0 h 1e6))
      (let [r {:x (* x scale) :y (* y scale) :width (* w scale) :height (* h scale)}]
        (when (every? sane? (vals r))
          {:rect r
           :angle (let [deg (when (finite? rotation) (* (/ 180 js/Math.PI) rotation))]
                    (if (finite? deg) (mod deg 360) 0))})))))

(def ^:private kinds {"CreateBlock" :block "CreateLine" :line "CrGr" :group "cva" :activity})

(def ^:private class-names
  {"DefaultAdvancedSwimLaneBlock" "AdvancedSwimLaneBlock" "DefaultRectangleContainerBlock" "RectangleContainerBlock"})

(defn- node
  "The node of object `o` of the chart, nil when it is not one. Original: jGf with ZFf."
  [o]
  (let [{:keys [id Action]} o
        kind (or (get kinds (:Action Action))
                 (when (and (= "NoOp" (:Action Action)) (:IsGenerator o)) :generator))
        props (if (= :generator kind) (get-in o [:GeneratorData :p]) (:Properties Action))
        props (if (map? props) props {})]
    (when (and kind (string? id) (not (#{1 true} (:Hidden props))))
      (let [class (case kind
                    :generator (:ClassName props)
                    :activity "VisualActivity"
                    (let [c (:Class Action)
                          c (if (string? c) (or (second (re-find #"Spark([A-Z]\w*)" c)) c) c)]
                      (get class-names c c)))]
        (merge {:id id :kind kind :props props :class class
                :z (if (finite? (:ZOrder props)) (:ZOrder props) 0)
                :flip-x? (true? (:FlipX props)) :flip-y? (true? (:FlipY props))}
               (when (#{:block :activity :generator} kind) (placement props)))))))

(defn- line-rect
  "The rect of line `n` from where its ends are, when both are. Original: nIf."
  [n]
  (let [[a b] (map #(some-> (get (:props n) %) point) [:Endpoint1 :Endpoint2])]
    (when (and a b)
      {:x (min (:x a) (:x b)) :y (min (:y a) (:y b)) :width (js/Math.abs (- (:x b) (:x a))) :height (js/Math.abs (- (:y b) (:y a)))})))

(defn- group-of
  "{member id -> group id}. Original: rGf."
  [groups]
  (reduce (fn [acc {:keys [id props]}]
            (reduce (fn [acc k]
                      (let [m (name k)]
                        (when (or (contains? acc m) (= m id)) (reject :invalid-hierarchy))
                        (assoc acc m id)))
                    acc (when (map? (:Members props)) (keys (:Members props)))))
          {} groups))

(defn container?
  "Whether the node holds what lies inside it: a section, lane or activity, or a block that
  magnetizes (or is a browser or window). Original: vGf."
  [{:keys [kind props class]}]
  (or (contains? #{:section :lane :activity} kind)
      (and (= :block kind) (or (true? (:Magnetize props)) (contains? #{"UI2BrowserBlock" "UI2WindowBlock"} class)))))

(defn pool?
  "Whether the node is a pool of swimlanes. Original: xGf."
  [{:keys [kind class]}]
  (and (= :block kind)
       (contains? #{"UMLMultiLanePoolBlock" "UMLMultidimensionalSwimlane" "BPMNAdvancedPoolBlock" "AdvancedSwimLaneBlock" "UMLSwimLaneBlockV2"} class)))

(defn- quarter-turned
  "`r` with its sides swapped about its center when the angle is a quarter turn. Original: dZa."
  [r angle]
  (if (#{90 270} angle)
    (let [{:keys [x y width height]} r]
      {:x (+ x (/ (- width height) 2)) :y (+ y (/ (- height width) 2)) :width height :height width})
    r))

(defn- area [{:keys [width height]}] (* width height))

(defn- lower-bound
  "The first index of sorted `v` whose element is not below `x`. Original: zFf."
  [v x]
  (loop [lo 0 hi (count v)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (< (nth v mid) x) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(defn braces?
  "Whether the node is a bracket or brace. Original: mIf."
  [{:keys [kind class]}]
  (and (= :block kind) (contains? #{"BracketBlock" "BraceBlock"} class)))

(defn- brace-parts
  "The two braces that make a bracket, and its title when it has one; each owned by it. Original: uIf's
  braces."
  [{:keys [id props rect angle z]}]
  (let [part {:rect rect :angle angle :z z :owner id}
        title (:FloatingTitle props)]
    (cond-> [(assoc part :id (str id "/brace-0") :kind :brace :class "Brace" :side 0 :props props)
             (assoc part :id (str id "/brace-1") :kind :brace :class "Brace" :side 1 :props props)]
      (and (string? (:t title)) (not (str/blank? (:t title))))
      (conj (assoc part :id (str id "/title") :kind :caption :class "Caption" :props {:Text title})))))

(defn- chart-nodes
  "The nodes that can be made something of: blocks and activities need a rect. Original: nGf."
  [nodes]
  (filter (fn [{:keys [kind rect]}] (or (not (#{:block :activity} kind)) (some? rect))) nodes))

(defn normalize
  "{:nodes [node] :by-id {id node} :elements {...}} of the chart `doc` ({:Objects [...]
  :Elements {...}}): each node has its :parent (the id of its group, or of the container it lies
  in), and a parent comes before what it holds, siblings by z. Throws {:reason} for a chart that
  can't be used. Original: uIf."
  [doc]
  (let [objects (:Objects doc)]
    (when-not (and (map? doc) (sequential? objects)) (reject :invalid-objects))
    (when (> (count objects) 5000) (reject :too-large))
    (let [nodes (vec (keep node objects))]
      (when-not (or (empty? nodes) (apply distinct? (map :id nodes))) (reject :invalid-objects))
      (let [nodes (vec (chart-nodes nodes))
            nodes (into nodes (mapcat #(when (braces? %) (brace-parts %))) nodes)
            by-id (into {} (map (juxt :id identity)) nodes)
            group-ids (group-of (filter #(= :group (:kind %)) nodes))
            group (fn [id] (let [g (get group-ids id)] (when (contains? by-id g) g)))
            members (group-by group (keys by-id))
            z-of (let [memo (atom {})]
                   (fn z [id depth]
                     (when (> depth 32) (reject :invalid-hierarchy))
                     (or (get @memo id)
                         (let [n (get by-id id)
                               v (if (= :group (:kind n))
                                   (reduce min js/Infinity (map #(z % (inc depth)) (get members id)))
                                   (:z n))]
                           (swap! memo assoc id v)
                           v))))
            rect-of (let [memo (atom {})]
                      (fn r [id depth]
                        (when (> depth 32) (reject :invalid-hierarchy))
                        (if (contains? @memo id)
                          (get @memo id)
                          (let [n (get by-id id)
                                v (cond (= :group (:kind n)) (rect/bounding-rect (keep #(r % (inc depth)) (get members id)))
                                        (= :line (:kind n)) (line-rect n)
                                        :else (let [{:keys [rect angle]} n]
                                                (if (or (nil? rect) (container? n)) rect (quarter-turned rect (mod (* 90 (js/Math.round (/ (or angle 0) 90))) 360)))))]
                            (swap! memo assoc id v)
                            v))))
            containers (vec (sort-by (fn [c] [(:area c) (- (:z c))])
                                     (map #(assoc % :area (area (:rect %))) (filter container? (vals by-id)))))
            areas (mapv :area containers)
            owner-of (fn [n]
                       (or (:owner n)
                           (when-let [r (rect-of (:id n) 0)]
                             (let [id (:id n) z (z-of id 0) a (area r) container-self? (container? n)]
                               (some (fn [c]
                                       (let [cr (:rect c)]
                                         (when (and (< (:z c) z)
                                                    (or (< a (:area c)) (not container-self?))
                                                    (<= (dec (:x cr)) (:x r)) (<= (dec (:y cr)) (:y r))
                                                    (<= (+ (:x r) (:width r)) (+ (:x cr) (:width cr) 1))
                                                    (<= (+ (:y r) (:height r)) (+ (:y cr) (:height cr) 1))
                                                    (not= id (:id c)) (not= id (:owner c))
                                                    (not (loop [x (group (or (:owner c) (:id c))) i 0]
                                                           (cond (nil? x) false (= x id) true
                                                                 (> i 32) (reject :invalid-hierarchy)
                                                                 :else (recur (group x) (inc i))))))
                                           (:id c))))
                                     (subvec containers (lower-bound areas a)))))))
            parent (into {} (map (fn [[id n]] [id (or (group id) (owner-of n))])) by-id)
            children (group-by parent (keys by-id))
            sorted (fn [ids] (sort-by #(z-of % 0) ids))
            ordered (atom [])
            visit (fn visit [id depth]
                    (when (> depth 32) (reject :invalid-hierarchy))
                    (swap! ordered conj (assoc (get by-id id) :parent (get parent id)))
                    (doseq [c (sorted (get children id))] (visit c (inc depth))))]
        (doseq [id (sorted (get children nil))] (visit id 0))
        (when (< (count @ordered) (count by-id)) (reject :invalid-hierarchy))
        {:nodes @ordered :by-id (into {} (map (juxt :id identity)) @ordered) :elements (or (:Elements doc) {})}))))
