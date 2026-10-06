(ns geom.paper
  "Vector paths stored on shape objects (`:path`).

  The original client serializes them in paper.js's JSON export format:
    [\"Path\", {\"applyMatrix\": true, \"segments\": [[point, handle-in, handle-out] ...], \"closed\": true}]
  and [\"CompoundPath\", {\"applyMatrix\": true, \"children\": [path ...]}].
  Segments keep their exact numbers so documents round-trip unchanged.")

(declare ->json)

(deftype Path [kind segments closed? children]
  IEquiv
  (-equiv [_ other]
    (and (instance? Path other)
         (let [^Path other other]
           (and (= kind (.-kind other)) (= segments (.-segments other))
                (= closed? (.-closed? other)) (= children (.-children other))))))
  IHash
  (-hash [_] (hash [kind segments closed? children]))
  IPrintWithWriter
  (-pr-writer [this writer _] (-write writer (str "#paper " (pr-str (->json this))))))

(defn- ->data [^Path p]
  (if (= "CompoundPath" (.-kind p))
    ["CompoundPath" (cond-> {"applyMatrix" true}
                      (seq (.-children p)) (assoc "children" (mapv ->data (.-children p))))]
    ["Path" (cond-> {"applyMatrix" true}
              (seq (.-segments p)) (assoc "segments" (.-segments p))
              (.-closed? p) (assoc "closed" true))]))

(defn- <-data [[kind props]]
  (if (= "CompoundPath" kind)
    (Path. kind nil false (mapv <-data (get props "children")))
    (Path. kind (vec (get props "segments")) (boolean (get props "closed")) nil)))

(defn ->json [p] (js/JSON.stringify (clj->js (->data p))))

(defn from-json [s]
  (when-not (string? s) (throw (js/Error. "#paper value must be string.")))
  (<-data (js->clj (js/JSON.parse s))))

(defn path [segments closed?] (Path. "Path" (vec segments) closed? nil))

(defn- translate-segment [seg dx dy]
  (if (number? (first seg))
    [(+ (first seg) dx) (+ (second seg) dy)]
    (assoc seg 0 (let [[x y] (first seg)] [(+ x dx) (+ y dy)]))))

(defn translate
  "Moves path `p` by (dx, dy). Handles are relative to their points."
  [^Path p dx dy]
  (if (= "CompoundPath" (.-kind p))
    (Path. (.-kind p) nil false (mapv #(translate % dx dy) (.-children p)))
    (Path. (.-kind p) (mapv #(translate-segment % dx dy) (.-segments p)) (.-closed? p) nil)))

(defn- scale-segment [seg sx sy ox oy]
  (let [pt (fn [[x y]] [(+ ox (* (- x ox) sx)) (+ oy (* (- y oy) sy))])
        h (fn [[x y]] [(* x sx) (* y sy)])]
    (if (number? (first seg))
      (pt seg)
      (cond-> (assoc seg 0 (pt (nth seg 0)))
        (> (count seg) 1) (update 1 h)
        (> (count seg) 2) (update 2 h)))))

(defn scale
  "Scales path `p` by (sx, sy) about (ox, oy). Original: paper.js's
  Path.scale."
  [^Path p sx sy ox oy]
  (if (= "CompoundPath" (.-kind p))
    (Path. (.-kind p) nil false (mapv #(scale % sx sy ox oy) (.-children p)))
    (Path. (.-kind p) (mapv #(scale-segment % sx sy ox oy) (.-segments p)) (.-closed? p) nil)))

(defn segments-of [^Path p] (.-segments p))

(defn children-of
  "The paths a compound path is made of."
  [^Path p]
  (.-children p))

(defn compound
  "A compound path of `children`. Original: paper.js's CompoundPath."
  [children]
  (Path. "CompoundPath" nil false (vec children)))

(defn- rotate-segment [seg c s cx cy]
  ;; Paper's Matrix.rotate then _transformCoordinates, step for step, so the
  ;; floats come out the same.
  (let [tx (+ (- cx (* cx c)) (* cy s))
        ty (- (- cy (* cx s)) (* cy c))
        pt (fn [[x y]] [(+ (* x c) (* y (- s)) tx) (+ (* x s) (* y c) ty)])
        h (fn [[x y]] [(+ (* x c) (* y (- s))) (+ (* x s) (* y c))])]
    (if (number? (first seg))
      (pt seg)
      (cond-> (assoc seg 0 (pt (nth seg 0)))
        (> (count seg) 1) (update 1 h)
        (> (count seg) 2) (update 2 h)))))

(defn rotate
  "Path `p` turned `deg` degrees (clockwise on screen) about (cx, cy).
  Original: paper.js's rotate."
  [^Path p deg cx cy]
  (let [r (/ (* deg js/Math.PI) 180)
        ;; Quarter turns are exact, as paper.js's Matrix.rotate makes them.
        [c s] (case (mod deg 360) 90 [0 1] 180 [-1 0] 270 [0 -1] [(js/Math.cos r) (js/Math.sin r)])]
    (if (= "CompoundPath" (.-kind p))
      (Path. (.-kind p) nil false (mapv #(rotate % deg cx cy) (.-children p)))
      (Path. (.-kind p) (mapv #(rotate-segment % c s cx cy) (.-segments p)) (.-closed? p) nil))))

(defn arc-through
  "The open arc from `a` through `b` to `c` ([x y] each), in parts of at most
  90°. Original: paper.js's Path.Arc (from, through, to)."
  [[ax ay] [bx by] [cx cy]]
  (let [d (* 2 (+ (* ax (- by cy)) (* bx (- cy ay)) (* cx (- ay by))))
        sq #(+ (* %1 %1) (* %2 %2))
        ox (/ (+ (* (sq ax ay) (- by cy)) (* (sq bx by) (- cy ay)) (* (sq cx cy) (- ay by))) d)
        oy (/ (+ (* (sq ax ay) (- cx bx)) (* (sq bx by) (- ax cx)) (* (sq cx cy) (- bx ax))) d)
        r (js/Math.hypot (- ax ox) (- ay oy))
        ang #(js/Math.atan2 (- %2 oy) (- %1 ox))
        a0 (ang ax ay) a1 (ang bx by) a2 (ang cx cy)
        norm #(let [v (mod % (* 2 js/Math.PI))] v)
        ;; Go the way that passes through b.
        cw? (< (norm (- a1 a0)) (norm (- a2 a0)))
        extent (if cw? (norm (- a2 a0)) (- (norm (- a2 a0)) (* 2 js/Math.PI)))
        n (js/Math.ceil (/ (js/Math.abs extent) (/ js/Math.PI 2)))
        step (/ extent n)
        z (* r (/ 4 3) (js/Math.tan (/ step 4)))
        seg (fn [t first? last?]
              (let [x (+ ox (* r (js/Math.cos t))) y (+ oy (* r (js/Math.sin t)))
                    tx (- (js/Math.sin t)) ty (js/Math.cos t)]
                [[x y] (if first? [0 0] [(* -1 z tx) (* -1 z ty)]) (if last? [0 0] [(* z tx) (* z ty)])]))]
    (path (for [i (range (inc n))] (seg (+ a0 (* i step)) (zero? i) (= i n))) false)))

(defn path? [x] (instance? Path x))

(defn- segment-parts
  "[point handle-in handle-out] of a segment (a bare point has no handles)."
  [seg]
  (if (number? (first seg)) [seg [0 0] [0 0]] [(nth seg 0) (nth seg 1 [0 0]) (nth seg 2 [0 0])]))

(defn path-data
  "SVG path data of `p` with numbers rounded to `precision` decimals, as
  paper.js's getPathData writes it (relative commands)."
  [^Path p precision]
  (if (= "CompoundPath" (.-kind p))
    (apply str (map #(path-data % precision) (.-children p)))
    (let [m (js/Math.pow 10 precision)
          num #(str (/ (js/Math.round (* % m)) m))
          pair #(str (num %1) "," (num %2))
          parts (array)
          state (volatile! nil)
          add! (fn [seg skip-line?]
                 (let [[[x y] [ix iy] [ox oy]] (segment-parts seg)]
                   (if-let [{:keys [px py hx hy]} @state]
                     (let [inx (+ x ix) iny (+ y iy)]
                       (if (and (= inx x) (= iny y) (= hx px) (= hy py))
                         (when-not skip-line?
                           (let [dx (- x px) dy (- y py)]
                             (.push parts (cond (zero? dx) (str "v" (num dy))
                                                (zero? dy) (str "h" (num dx))
                                                :else (str "l" (pair dx dy))))))
                         (.push parts (str "c" (pair (- hx px) (- hy py)) " " (pair (- inx px) (- iny py))
                                           " " (pair (- x px) (- y py))))))
                     (.push parts (str "M" (pair x y))))
                   (vreset! state {:px x :py y :hx (+ x ox) :hy (+ y oy)})))
          segs (.-segments p)]
      (doseq [s segs] (add! s false))
      (when (and (.-closed? p) (seq segs))
        (add! (first segs) true)
        (.push parts "z"))
      (.join parts ""))))
