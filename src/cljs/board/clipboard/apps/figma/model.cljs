(ns board.clipboard.apps.figma.model
  "The nodes of a FigJam paste (see board.clipboard.apps.figma.read) put in order: which of them are
  made into objects (the visible ones that have a size, of the selected nodes and what lies in them),
  where each is on the board (its rect and angle, from the transforms of its ancestors), and which
  node it lies in (the section, frame or group it is within).
  Original: board.clipboard.figjam.normalize (ECf with f0, SBf, TBf, WBf, XBf; main.js:258850-259029)."
  (:require [board.clipboard.apps.figma.kiwi :as kiwi]
            [geom.rect :as rect]))

(def ^:private finite? rect/finite-number?)

(def ^:private identity-matrix [1 0 0 1 0 0])

(def ^:private max-depth 32)

(defn guid
  "[session local] of a guid of a node, nil when it is not one. Original: f0."
  [{:keys [sessionID localID]}]
  (when (and (finite? sessionID) (finite? localID)) [sessionID localID]))

(defn parent-guid
  "The guid of the node `n` lies in. Original: SBf."
  [n]
  (guid (get-in n [:parentIndex :guid])))

(defn multiply
  "The matrix `a` times `b` (6 numbers, the first two columns and the translation). Original: TBf."
  [[a0 a1 a2 a3 a4 a5] [b0 b1 b2 b3 b4 b5]]
  [(+ (* a0 b0) (* a2 b1)) (+ (* a1 b0) (* a3 b1))
   (+ (* a0 b2) (* a2 b3)) (+ (* a1 b2) (* a3 b3))
   (+ (* a0 b4) (* a2 b5) a4) (+ (* a1 b4) (* a3 b5) a5)])

(defn transform-point
  "The point `p` moved by matrix `m`, nil when it is not a point. Original: WBf."
  [[a b c d e f] {:keys [x y]}]
  (when (and (finite? x) (finite? y))
    {:x (+ (* a x) (* c y) e) :y (+ (* b x) (* d y) f)}))

(defn- sane? [x] (and (finite? x) (<= (js/Math.abs x) 1e7)))

(defn point?
  "Whether `p` is a point of a sane place. Original: VBf."
  [{:keys [x y]}]
  (and (sane? x) (sane? y)))

(defn- rect-and-angle
  "{:rect :angle} (degrees) of node `n` of the matrix `m` that puts it on the board, nil when its size
  or place is not usable. Original: XBf."
  [{:keys [size]} [a b c d :as m]]
  (let [{x :x y :y} size]
    (when (and (finite? x) (finite? y) (<= 0 x 1e6) (<= 0 y 1e6))
      (let [sx (js/Math.hypot a b) sy (js/Math.hypot c d)
            w (* x sx) h (* y sy)
            centre (transform-point m {:x (/ x 2) :y (/ y 2)})
            r (when centre {:x (- (:x centre) (/ w 2)) :y (- (:y centre) (/ h 2)) :width w :height h})]
        (when (and r (every? sane? (vals r)) (pos? sx) (pos? sy))
          {:rect r :angle (* (/ 180 js/Math.PI) (js/Math.atan2 b a))})))))

(defn- container?
  "Whether node `n` holds others (they lie in its object). Original: mCf."
  [{:keys [type]}]
  (contains? #{"SECTION" "FRAME" "GROUP"} type))

(defn- matrix-of
  "The matrix of the transform of a node (identity without one), nil when it is not made of numbers."
  [t]
  (if t
    (let [v (mapv #(get t %) [:m00 :m10 :m01 :m11 :m02 :m12])]
      (when (every? finite? v) v))
    identity-matrix))

(defn normalize
  "{:nodes [node] :by-id :children :roots} of a payload ({:nodeChanges :clipboardSelectionRegions}): the
  nodes to make objects of, in the order they are drawn, each {:id :parent :rect :angle :world
  :parent-world :source}, and every node by guid with its children (by guid) in their order. Throws
  {:reason} for a payload that is not consistent. Original: ECf."
  [{:keys [nodeChanges clipboardSelectionRegions]}]
  (let [by-id (into {} (map (fn [n] [(guid (:guid n)) n])) nodeChanges)
        selected (vec (distinct (map guid (mapcat :nodes clipboardSelectionRegions))))
        roots (set selected)
        children (group-by parent-guid nodeChanges)
        memo (volatile! {})
        out (volatile! [])]
    (when (or (contains? by-id nil) (not= (count by-id) (count nodeChanges))) (kiwi/reject! :invalid-objects))
    (letfn [(entry [id depth]
              (when (>= depth max-depth) (kiwi/reject! :invalid-hierarchy))
              (or (get @memo id)
                  (when-let [n (get by-id id)]
                    (let [parent (entry (parent-guid n) (inc depth))
                          pw (if parent (:world parent) identity-matrix)
                          local (matrix-of (:transform n))
                          e {:parent-world pw
                             :world (when (and pw local) (multiply pw local))
                             :visible? (boolean (and (not= false (:visible n)) (not (:internalOnly n))
                                                     (not= "REMOVED" (:phase n)) (not= false (:visible? parent))))}]
                      (vswap! memo assoc id e)
                      e))))
            (walk [n parent depth]
              (when (> depth max-depth) (kiwi/reject! :invalid-hierarchy))
              (let [id (guid (:guid n))
                    {:keys [world parent-world visible?]} (entry id 0)]
                (when (and visible? (not (contains? #{"DOCUMENT" "CANVAS"} (:type n))))
                  (let [placed (when world (rect-and-angle n world))
                        made? (and placed (or (= "CONNECTOR" (:type n))
                                              (and (pos? (get-in placed [:rect :width])) (pos? (get-in placed [:rect :height])))))
                        inside (if (and made? (container? n)) id parent)]
                    (when made?
                      (vswap! out conj (merge placed {:id id :parent parent :world world :parent-world parent-world :source n})))
                    (doseq [c (sort-by #(get-in % [:parentIndex :position] "") (get children id))]
                      (walk c inside (inc depth)))))))
            (selected-above? [id]
              (loop [p (parent-guid (get by-id id)) steps 0]
                (cond (nil? p) false
                      (>= steps max-depth) (kiwi/reject! :invalid-hierarchy)
                      (contains? roots p) true
                      :else (recur (parent-guid (get by-id p)) (inc steps)))))]
      (doseq [id selected]
        (when-not (contains? by-id id) (kiwi/reject! :invalid-objects))
        (when-not (selected-above? id) (walk (get by-id id) nil 0))))
    {:nodes @out :by-id by-id :children children :roots roots}))
