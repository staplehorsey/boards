(ns board.connector.model.elbow
  "Routing an elbow connector: the runs (:edges) of the orthogonal path
  between its ends, leaving each attached object from the side its end is
  on, around both objects, through the runs pinned by hand. Original:
  board.connector.model.elbow (zDd and its helpers, main.js:216286-218335).

  A route is first planned as a list of items, from one end to the other:
    {:kind :endpoint :pos p}            an end (p has :x :y, and :dir, the
                                        side it leaves by, and :rel-axis)
    {:kind :pin :axis a :coord c}       a run pinned at axis a = c
    {:kind :half-plane :axis a :coord c :inner-coord i :outward o}
                                        the stem leaving an object's side
    {:kind :semi-pin :axis a :coord c}  a run placed to go around an object
  then adjusted by a series of passes, and turned into runs: {:x c} or
  {:y c}, with :c true when they were placed automatically (a run without
  :c is pinned).
  An object is seen as a box: its :inner rect and the :outer rect 48 around.
  The arithmetic keeps the original's operation order, so the runs come out
  to the same floats."
  (:refer-clojure :exclude [abs spread]))

(def ^:private stem 16)
(def ^:private clearance 48)

;; ---------------------------------------------------------------------------
;; Small helpers

(defn other-axis
  "Original: aF."
  [axis]
  (case axis :x :y :y :x))

(defn edge-axis
  "Original: VBd."
  [edge]
  (if (:x edge) :x :y))

(defn valid-edge?
  "Original: A6b."
  [e]
  (let [x? (some? (:x e)) y? (some? (:y e)) d (if x? (:x e) (:y e))]
    (and (map? e) (not= x? y?) (number? d) (js/isFinite d))))

(defn pinned?
  "A run placed by hand. Original: nF."
  [e]
  (and (valid-edge? e) (not (true? (:c e)))))

(defn- abs [n] (js/Math.abs n))

(defn- span
  "[lo hi] of `rect` on `axis`. Original: TR."
  [{:keys [x y width height]} axis]
  (case axis :x [x (+ x width)] :y [y (+ y height)]))

(defn- sorted-pair
  "Original: RR."
  [a b]
  (if (<= a b) [a b] [b a]))

(defn- auto-edge
  "Original: SR."
  [axis coord]
  {axis coord :c true})

(defn- semi-pin
  "Original: gCd."
  [axis coord]
  {:kind :semi-pin :axis axis :coord coord})

(defn- item->edge
  "Original: hCd."
  [item axis coord]
  (case (:kind item)
    :pin {axis coord}
    (:half-plane :semi-pin) (auto-edge axis coord)))

(defn- half-plane? [item] (= :half-plane (:kind item)))
(defn- pin? [item] (= :pin (:kind item)))
(defn- stem-or-pin? [item] (contains? #{:half-plane :pin} (:kind item)))
(defn- some-pin? [item] (contains? #{:pin :semi-pin} (:kind item)))

(defn- stems
  "The route's leading and trailing half-planes, and whether it has no pins.
  Original: iCd."
  [route]
  [(let [i (second route)] (when (half-plane? i) i))
   (let [i (last (butlast route))] (when (half-plane? i) i))
   (not-any? pin? route)])

(defn- strictly-inside?
  "Original: jCd."
  [box {px :x py :y}]
  (boolean (when-let [r (:inner box)]
             (let [[x0 x1] (span r :x) [y0 y1] (span r :y)]
               (and (< x0 px) (< px x1) (< y0 py) (< py y1))))))

(defn- overlap?
  "Open intervals [a b] and [c d] overlap. Original: kCd."
  [[a b] [c d]]
  (and (< a d) (< c b)))

(defn- crosses?
  "Whether the run at `axis` = `v`, from `c` to `d` along the other axis,
  crosses one of `boxes` (strictly within it on `axis` when `strict?`).
  Original: lCd."
  [axis v c d boxes strict?]
  (let [m (other-axis axis)
        [q r] (sorted-pair c d)]
    (boolean (some (fn [box]
                     (let [inner (:inner box)
                           [y b] (span inner axis)
                           [t u] (span inner m)]
                       (and (if strict? (and (< y v) (< v b)) (and (<= y v) (<= v b)))
                            (overlap? [q r] [t u]))))
                   boxes))))

(defn- run-crosses?
  "Original: UR."
  [axis v [c d] box]
  (crosses? axis v c d [box] false))

(defn- inside-box?
  "Original: mCd."
  [p box]
  (if box
    (let [r (:inner box)]
      (when (and r p)
        (let [[x0 x1] (span r :x) [y0 y1] (span r :y)]
          (and (< x0 (:x p)) (< (:x p) x1) (< y0 (:y p)) (< (:y p) y1)))))
    box))

(defn- near-box?
  "Whether `p`, or `p` 16 beyond the stem `half`, is inside `box`, or `p`
  is level with its inside. Original: nCd."
  [p half box]
  (or (inside-box? p box)
      (inside-box? (update p (:axis half) (case (:outward half) :dec #(- % stem) :inc #(+ % stem))) box)
      (let [b (:axis half)
            o (other-axis b)
            [d g] (span (:inner box) o)
            [c k] (span (:inner box) b)]
        (and (<= d (get p o)) (<= (get p o) g) (< c (get p b)) (< (get p b) k)))))

(defn- coord-of
  "The coordinate an item fixes on `axis`, if any. Original: oCd."
  [item axis]
  (case (:kind item)
    :endpoint (get (:pos item) axis)
    (:pin :half-plane :semi-pin) (when (= axis (:axis item)) (:coord item))))

(defn- spans
  "Original: pCd."
  [axis items]
  (inc (count (take-while #(and (stem-or-pin? %) (= (other-axis axis) (:axis %))) items))))

(defn- spread
  "Where a run on `axis` goes from point `p` toward the next coordinate the
  `items` fix, sharing the distance with the runs between. Original: qCd."
  [p axis items base n]
  (let [k (some #(coord-of % axis) items)
        a (get p axis)]
    (if (nil? k)
      a
      (let [c (spans axis items)]
        (- k (* (/ (- k (or base a)) (or n (inc c))) c))))))

(defn- outer-edges [axis boxes]
  (distinct (mapcat #(span (:outer %) axis) boxes)))

(defn- blocking-edges
  "Coordinates on `axis` at the boxes' outer edges where a run across span
  `b` would cross a box. Original: rCd."
  [axis b boxes]
  (filter (fn [d] (some #(run-crosses? axis d b %) boxes))
          (outer-edges axis boxes)))

(defn- free-edges
  "Coordinates on `axis` at the boxes' outer edges clear of every box in the
  way of span `b`. Original: sCd."
  [axis b boxes]
  (let [d (other-axis axis)
        in-way (filter #(overlap? b (span (:inner %) d)) boxes)]
    (filter (fn [k] (every? (fn [box] (let [[m q] (span (:outer box) axis)] (or (<= k m) (>= k q)))) in-way))
            (outer-edges axis boxes))))

(defn- nearest
  "Of `coll`, the value nearest `a`, the larger on a tie. Original: uCd."
  [a coll]
  (reduce (fn [best c]
            (if (pos? (compare [(- (abs (- best a))) best] [(- (abs (- c a))) c])) best c))
          (first coll) (rest coll)))

(defn- gap-between
  "The gap on `axis` between two boxes in the way of span `b`, if any.
  Original: vCd."
  [axis b boxes]
  (let [d (sort-by first (map #(span (:inner %) axis)
                              (filter #(overlap? b (span (:inner %) (other-axis axis))) boxes)))]
    (when (= 2 (count d))
      (let [[[_ c] [g _]] d]
        (when (< c g) [c g])))))

(defn- clamp
  "Original: Bk."
  [x lo hi]
  (min (max x lo) hi))

(defn- mid
  "Original: Qya."
  [a b]
  (/ (+ a b) 2))

;; ---------------------------------------------------------------------------
;; The objects and the ends

(defn box
  "Original: QBd."
  [object]
  (when-let [r (get-in object [:data :rect])]
    {:inner r :outer (assoc r :x (- (:x r) clearance) :y (- (:y r) clearance)
                            :width (+ (:width r) (* 2 clearance)) :height (+ (:height r) (* 2 clearance)))}))

(defn- side
  "Where the side `dir` of `box` is. Original: UBd."
  [dir {:keys [inner outer]}]
  (case dir
    :up {:axis :y :coord (:y outer) :inner-coord (:y inner) :outward :dec}
    :down {:axis :y :coord (+ (:y outer) (:height outer)) :inner-coord (+ (:y inner) (:height inner)) :outward :inc}
    :left {:axis :x :coord (:x outer) :inner-coord (:x inner) :outward :dec}
    :right {:axis :x :coord (+ (:x outer) (:width outer)) :inner-coord (+ (:x inner) (:width inner)) :outward :inc}))

(defn- opposite
  "Original: WBd."
  [dir]
  (case dir :up :down :down :up :left :right :right :left))

(defn- turn-toward-pin
  "`center` leaving the other way when the first pinned run is behind it,
  unless the other object is between. Original: XBd."
  [center own pin other]
  (let [g (when own (:dir center))]
    (if g
      (let [{:keys [axis outward]} (side g own)
            q (get center axis)]
        (if (and pin
                 (= axis (edge-axis pin))
                 (let [t (get pin axis)]
                   (and (case outward :inc (< t q) :dec (> t q))
                        (not (when-let [v (:inner other)]
                               (let [[lo hi] (span v axis)]
                                 (case outward
                                   :dec (and (<= q lo) (<= hi t))
                                   :inc (and (>= q hi) (>= lo t)))))))))
          (assoc center :dir (opposite g))
          center))
      center)))

(defn- stem-axis [dir] (case dir (:up :down) :x (:left :right) :y))

(defn- on-stem?
  "Whether pinned run `edge` lies along the stem leaving `center`.
  Original: YBd."
  [edge center]
  (when-let [c (:dir center)]
    (let [d (edge-axis edge)]
      (and (= d (stem-axis c)) (= (get edge d) (get center d))))))

(defn- crosses-stem?
  "Original: ZBd."
  [edge center rest-edges other-center]
  (when-let [g (:dir center)]
    (let [k (stem-axis g)
          m (edge-axis edge)
          q (other-axis m)
          r (or (some (fn [b] (let [c (edge-axis b)] (when (= c q) (get b c)))) rest-edges)
                (get other-center q))
          t (get center q)
          v (case g (:right :down) 1 (:left :up) -1)]
      (and (= m k)
           (<= (abs (- (get edge m) (get center m))) 2)
           (> (abs (- (get edge m) (get other-center m))) 2)
           (if r (< (* v (- r t)) 0) r)))))

(defn- onto-center
  "Original: $Bd."
  [edge center]
  (let [c (edge-axis edge)] (assoc edge c (get center c))))

(defn- leaving
  "The stem leaving `center`'s side, unless the first run already does.
  Original: bCd."
  [center own first-item]
  (let [d (:dir center)]
    (when (and d own)
      (let [c (if first-item
                (or (on-stem? first-item center)
                    (let [{:keys [axis coord]} (side d own)
                          k (edge-axis first-item)]
                      (or (and (= k axis) (= (get first-item k) coord))
                          (let [{:keys [axis inner-coord outward]} (side d own)
                                m (edge-axis first-item)]
                            (if (= m axis)
                              (let [c (get first-item m)
                                    dist (case outward :inc (- c inner-coord) :dec (- inner-coord c))]
                                (and (<= stem dist) (< dist clearance)))
                              false)))))
                first-item)]
        (when-not c (assoc (side d own) :kind :half-plane))))))

(defn- pin-item
  "Original: cCd."
  [edge]
  (let [b (edge-axis edge)]
    {:kind :pin :axis b :coord (get edge b)}))

(defn- plan
  "The first plan of the route: the ends, the stems leaving their objects
  and the pinned runs. Original: eCd."
  [connector {k :from-center m :to-center} [q r]]
  (let [{:keys [from-internal? to-internal?] edges :edges} (:data connector)
        t (filterv pinned? edges)
        v (turn-toward-pin k q (first t) r)
        y (turn-toward-pin m r (peek t) q)
        inside? (fn [own p other]
                  (when (nil? own)
                    (and p other (let [{:keys [x y width height]} (:outer other)]
                                   (and (<= x (:x p)) (<= (:x p) (+ x width))
                                        (<= y (:y p)) (<= (:y p) (+ y height)))))))
        c (or from-internal? (when (:fixed-anchor m) (inside? r m q)))
        b (or to-internal? (when (:fixed-anchor k) (inside? q k r)))
        B (first t)
        C (boolean (and B (crosses-stem? B v (seq (subvec t 1)) m)))
        F (boolean (and B (not C) (on-stem? B v)))
        K (let [za (if F (subvec t 1) t)] (if C (assoc za 0 (onto-center B v)) za))
        N (peek K)
        T (boolean (and N (not (and C (= 1 (count K)))) (crosses-stem? N y (seq (rseq (pop K))) k)))
        da (boolean (and N (not T) (on-stem? N y)))
        ka (let [za (if da (pop K) K)] (if T (assoc za (dec (count za)) (onto-center N y)) za))
        clamp-stem (fn [za wa]
                     (let [ba (:inner-coord za) da (get wa (:axis za))]
                       (assoc za :coord (case (:outward za)
                                          :inc (if (< da ba) (:coord za) (clamp da (+ ba stem) (:coord za)))
                                          :dec (if (> da ba) (:coord za) (clamp da (:coord za) (- ba stem)))))))
        na (when-not (or c C)
             (when-let [za (leaving v q (first ka))]
               (if (and (inside? r m q) (not (:fixed-anchor m))) (clamp-stem za m) za)))
        ra (when-not (or b T)
             (when-let [za (leaving y r (peek ka))]
               (if (and (inside? q k r) (not (:fixed-anchor k))) (clamp-stem za k) za)))]
    (-> (cond-> [{:kind :endpoint :pos k}] na (conj na))
        (into (map pin-item) ka)
        (cond-> ra (conj ra))
        (conj {:kind :endpoint :pos m}))))

;; ---------------------------------------------------------------------------
;; Placing a run between two fixed coordinates

(defn- both-block?
  "Whether both boxes are in the way of span `b` on `axis`. Original: xCd."
  [axis b boxes]
  (= 2 (count (filter #(overlap? b (span (:inner %) axis)) boxes))))

(defn- blocked-spans
  "Original: yCd."
  [axis coord items boxes]
  (let [g (other-axis axis)
        a (take-while #(and (stem-or-pin? %) (= g (:axis %))) items)
        b (cons coord (map :coord a))]
    (count (filter #(both-block? g % boxes) (map (fn [[m k]] (sorted-pair m k)) (partition 2 1 b))))))

(defn- around
  "Where a run on `axis` from `p` goes around the boxes in the way.
  Original: wCd."
  [p axis items boxes g base n]
  (let [q (spread p axis items base n)
        a (some (fn [t] (and (overlap? g (span (:inner t) (other-axis axis)))
                             (let [[t0 t1] (span (:outer t) axis)] (and (< t0 q) (< q t1)))))
                boxes)]
    (if-not a
      q
      (let [a (some #(run-crosses? axis q g %) boxes)
            r (gap-between axis g boxes)
            c (delay (blocking-edges axis g boxes))
            k (delay (free-edges axis g boxes))]
        (cond
          (and r (not a) (<= (first r) q) (<= q (second r))) q
          (and r a) (let [a @c
                          a (if (some #(and (< (first r) %) (< % (second r))) a) a (cons (mid (first r) (second r)) a))]
                      (nearest q a))
          (seq @k) (nearest q @k)
          (and a (seq @c)) (nearest q @c)
          :else q)))))

(defn- place
  "The coordinate of the run on `axis` from point `a` to the next item.
  Original: zCd."
  [a b c d g k m q r t]
  (let [v (sort-by #(first (span (:inner %) b))
                   (filter #(overlap? g (span (:inner %) (other-axis b))) d))
        q (count (filter #(both-block? (other-axis b) % d)
                         (map (fn [[da T]] (sorted-pair da T)) (partition 2 1 q))))
        t (+ q 1 (blocked-spans b t c d))
        y (and (some-pin? (first r))
               (some-pin? (second r))
               (seq v)
               (if (nil? (gap-between b g d))
                 (let [da (other-axis b)]
                   (boolean (some (fn [ka] (some (fn [na] (let [[lo hi] (span (:inner na) da)]
                                                            (and (< lo (:coord ka)) (< (:coord ka) hi))))
                                                  v))
                                  r)))
                 false))
        B (and (= 2 (count v))
               (let [T (- (first (span (:inner (second v)) b)) (second (span (:inner (first v)) b)))]
                 (and (<= 0 T) (< T 16))))]
    (cond
      (and (= 2 (count v)) (>= t 2))
      (let [[C F] v
            B (second (span (:outer C) b))
            K (first (span (:outer F) b))
            C (second (span (:inner C) b))
            F (first (span (:inner F) b))
            B (cond (>= (- K B) (* (- t 1) 16)) [B K]
                    (>= (- (- F 16) (+ C 16)) (* (- t 1) 16)) [(+ C 16) (- F 16)]
                    :else nil)]
        (if B
          (let [[m B] B
                F (or k (get a b))
                C (some #(coord-of % b) c)
                k (< F C)
                K (if (= (if k F C) m) 1 0)
                F (if (= (if k C F) B) 1 0)
                t (/ (- B m) (+ (- t 1) K F))
                q (+ q (if k K F))]
            (if k (+ m (* q t)) (- B (* q t))))
          (spread a b c k m)))

      B
      (let [q (spread a b c k m)]
        (if (some pin? r)
          q
          (let [t (free-edges b g d)]
            (if (seq t) (nearest q t) q))))

      :else
      (let [N (around a b c d g k m)]
        (if (and y
                 (let [T (get a b)
                       da (some #(coord-of % b) c)
                       ka (- (spans b c) 1)]
                   (if da
                     (and (not= T da)
                          (let [[T na] (sorted-pair T da)]
                            (or (< N T) (> N na) (< (abs (- da N)) (* ka 16)))))
                     da)))
          (spread a b c k m)
          N)))))

(defn- settle
  "Moves candidate `a` off the pinned runs beside it and around the boxes.
  Original: tCd."
  [a b c d g k m q r]
  (let [[N T] r
        oc (other-axis c)
        da (get b c)
        ka (some #(coord-of % c) d)
        na (reduce (fn [_ item]
                     (cond (coord-of item c) (reduced true)
                           (and (stem-or-pin? item) (= (:axis item) oc)) (reduced false)
                           :else nil))
                   true d)
        K (fn [x] (and (pin? N) (= (:axis N) oc) (< (abs (- x da)) 16)))
        F (fn [x] (and (pin? T) (= (:axis T) oc)
                       (if ka (and (not= ka da) (< (abs (- x ka)) 16)) ka)))
        B (fn [x] (if na (+ ka (* (if (< da ka) -1 1) 16)) x))
        C (fn [x] (+ da (* (cond (and ka (not= ka da)) (if (> ka da) 1 -1)
                                 (not= x da) (if (> x da) 1 -1)
                                 :else 1)
                           16)))
        y (fn [x] (boolean (some #(run-crosses? c x k %) g)))]
    (if-not (or (K a) (F a))
      a
      (let [ra (or m da)
            za (if ka (and (not= ka ra) (< (abs (- ka ra)) (* q 16))) ka)
            wa (spread b c d m q)
            Ba (let [x (if (K a) (C a) a)] (if (F a) (B x) x))
            Da (filterv (fn [[ab x]] (if x (and (pin? ab) (= (:axis ab) oc)) x)) [[N da] [T ka]])
            v (fn [[wb x] ab]
                (let [[Qb Fb] (span (:inner ab) oc)
                      [lo hi] (span (:inner ab) c)]
                  (and (< Qb (:coord wb)) (< (:coord wb) Fb) (< lo x) (< x hi))))
            pa (set (for [z Da box g :when (v z box)] box))
            t (fn [x] (every? (fn [ab] (or (contains? pa ab) (not (run-crosses? c x k ab)))) g))
            b (reduce (fn [acc [wb Fb]]
                        (reduce (fn [Qb Wb]
                                  (let [[xc fc] (span (:inner Wb) oc)
                                        [uc sc] (span (:outer Wb) c)]
                                    (if (and (< xc (:coord wb)) (< (:coord wb) fc))
                                      (cond (contains? pa Wb) Qb
                                            (<= Fb uc) (min Qb uc)
                                            (>= Fb sc) (max Qb sc)
                                            :else Qb)
                                      Qb)))
                                acc g))
                      wa Da)]
        (cond
          za wa
          (or (= wa a) (K wa) (F wa) (and (y wa) (not (y Ba))))
          (if (and (not= b wa) (not= b Ba) (not (K b)) (not (F b)) (t b)) b Ba)
          :else wa)))))

;; ---------------------------------------------------------------------------
;; The passes over the plan

(defn- beyond-stem?
  "Original: ACd."
  [half pin]
  (if pin
    (and (= (:axis half) (:axis pin))
         (case (:outward half)
           :inc (> (:coord pin) (:inner-coord half))
           :dec (< (:coord pin) (:inner-coord half))))
    pin))

(defn- pin-outward?
  "Original: BCd."
  [half pin p]
  (if pin
    (and (= (:axis half) (:axis pin))
         (let [b (:coord pin) c (get p (:axis half))]
           (case (:outward half) :inc (>= b c) :dec (<= b c))))
    pin))

(defn- stem-coord
  "Original: DCd."
  [half items]
  (let [c (first (filter pin? items))]
    (if (and (not (:wrap-stem half)) (beyond-stem? half c)) (:coord c) (:coord half))))

(defn- item-coord
  "Original: ECd."
  [item items]
  (case (:kind item)
    (:pin :semi-pin) (:coord item)
    :half-plane (stem-coord item items)))

(defn- stem-room
  "The coordinates fixed before and after the stem at `b` of `a`.
  Original: FCd."
  [a b c]
  (let [g (other-axis (:axis c))
        d (fn [m] (reduce (fn [_ r]
                            (if-let [q (coord-of r g)]
                              (reduced q)
                              (if (and (half-plane? r) (= (:axis r) (:axis c)) (= (:outward r) (:outward c)))
                                nil
                                (reduced nil))))
                          nil m))
        k (d (rseq (subvec a 0 b)))
        a (d (subvec a (inc b)))]
    (when (and k a) (sorted-pair k a))))

(defn- stem-short
  "Where the stem `b` stops short of a box in front of it. Original: GCd."
  [a b c d g]
  (let [k (:axis b) m (other-axis k) q (:inner-coord b) out (:outward b)]
    (some (fn [r]
            (let [[v y] (span (:inner r) k)
                  B (case out :dec y :inc v)
                  C (case out :dec v :inc y)
                  F (case out :dec (- q B) :inc (- B q))
                  K (case out :dec (- a B) :inc (- B a))
                  t (case out :dec (<= a C) :inc (>= a C))]
              (when (and (overlap? c (span (:inner r) m)) (not t))
                (cond
                  (and (> F 0) (< K (/ F 2)) (>= F 16)) (/ (+ B q) 2)
                  (and (> F 0) (< K (/ F 2)) g) (let [[r0 t1] (span (:outer r) k)] (case out :dec r0 :inc t1))
                  (and g (<= F 0) (< v a) (< a y)) (let [[r0 t1] (span (:outer r) k)]
                                                      (case out :dec (/ (+ v r0) 2) :inc (/ (+ y t1) 2)))
                  :else nil))))
          d)))

(defn- facing-stems
  "Stems facing each other with only pins across between: each a share of
  the gap out. Original: HCd."
  [a]
  (let [[c d] (stems a)
        g (filterv pin? a)]
    (if (and c d (seq g)
             (= (:axis c) (:axis d))
             (not= (:outward c) (:outward d))
             (every? #(= (other-axis (:axis c)) (:axis %)) g)
             (let [r (compare (:inner-coord d) (:inner-coord c))]
               (and (not= r 0) (= r (case (:outward c) :inc 1 :dec -1))
                    (< (* r (- (:coord d) (:coord c))) 16))))
      (let [k (:inner-coord c) m (:inner-coord d) q (/ (- m k) (+ (count g) 2))]
        (mapv (fn [r] (cond (identical? r c) (assoc r :coord (+ k q))
                            (identical? r d) (assoc r :coord (- m q))
                            :else r))
              a))
      a)))

(defn- shorten-stems
  "Original: ICd."
  [a b]
  (let [g (vec a)
        k (filterv half-plane? g)
        m (filterv pin? g)
        d (fn [q] (some (fn [r] (let [[lo hi] (span (:inner r) (:axis q))]
                                  (and (< lo (:coord q)) (< (:coord q) hi))))
                        b))
        c (fn [q] (boolean (and (every? #(= (other-axis (:axis q)) (:axis %)) m)
                                (some #(and (not (identical? % q)) (= (:axis %) (:axis q))
                                            (= (:outward %) (:outward q)) (not (d %)))
                                      k))))]
    (vec (map-indexed (fn [q r]
                        (if (half-plane? r)
                          (let [q (stem-room g q r)
                                q (when q (stem-short (:coord r) r q b (c r)))
                                q (or q (:coord r))]
                            (if (= q (:coord r)) r (assoc r :coord q)))
                          r))
                      g))))

(defn- pin-crosses-own?
  "Original: JCd."
  [a b c d]
  (let [a (:axis a) g (other-axis a) k (get b a) m (:coord c)]
    (if c (if d (and (= a (:axis c)) (run-crosses? g (get b g) (sorted-pair k m) d)) d) c)))

(defn- pin-through?
  "Original: KCd."
  [a b]
  (let [[lo hi] (span (:inner b) (:axis a))]
    (and (< lo (:coord a)) (< (:coord a) hi))))

(defn- pin-level?
  "Original: LCd."
  [a b c d]
  (let [a (other-axis (:axis a))
        c (get c a)
        b (if (and b (= (:axis b) a)) (:coord b) (get d a))]
    (and (number? c) (number? b) (< (abs (- c b)) 16))))

(defn- wrap-coord
  "Original: MCd."
  [a b]
  (let [[b0 d] (span (:outer b) (:axis a))]
    (/ (+ (:coord a) (case (:outward a) :dec d :inc b0)) 2)))

(defn- wrap-stems
  "Stems whose first pinned run is back across the other object wrap
  around it. Original: NCd."
  [a b c d g]
  (let [k (fn [da ka na ra za]
            (let [[Ba wa] (span (:outer da) ka)
                  na (if (< (abs (- na Ba)) (abs (- na wa))) Ba wa)
                  za (when (and za (= ka (:axis za))) (:coord za))
                  ra (if ra (and (= ka (:axis ra)) (< (abs (- na (:coord ra))) 16)) ra)]
              (if (or ra (if za (< (abs (- na za)) 16) za))
                (if (= na wa) Ba wa)
                na)))
        m (filterv pin? a)
        [r t] (stems a)
        v (first m)
        y (peek m)
        B (if r (pin-outward? r v d) r)
        C (if t (pin-outward? t y g) t)
        F (if B
            (let [da (pin-crosses-own? r d v c)]
              (if da (and (or (not (pin-through? v c)) (pin-level? r (second m) d g)) (not (near-box? d r c))) da))
            B)
        K (if C
            (let [da (pin-crosses-own? t g y b)]
              (if da (and (or (not (pin-through? y b)) (pin-level? t (peek (pop m)) g d)) (not (near-box? g t b))) da))
            C)
        N (when F (let [da (other-axis (:axis r))] (semi-pin da (k c da (get d da) t (second m)))))
        T (when K (let [da (other-axis (:axis t))] (semi-pin da (k b da (get g da) r (peek (pop m))))))]
    (vec (mapcat (fn [da]
                   (cond (and B (not F) (identical? da r)) []
                         (and C (not K) (identical? da t)) []
                         (and F (identical? da r)) [(assoc da :wrap-stem true :coord (wrap-coord da c)) N]
                         (and K (identical? da t)) [T (assoc da :wrap-stem true :coord (wrap-coord da b))]
                         :else [da]))
                 a))))

(defn- turn-stem
  "Original: OCd."
  [a b c d g]
  (when (and a (not (:wrap-stem a)) c d
             (= (other-axis (:axis a)) (:axis c)) (= (:axis a) (:axis d)))
    (let [k (:axis a) m (other-axis k)
          q (sorted-pair (get b m) (:coord c))
          r (:coord d)
          out (:outward a)
          t (case out :dec (- (:inner-coord a) 16) :inc (+ (:inner-coord a) 16))
          v (mid (:inner-coord a) r)
          y (case out :dec (min v t) :inc (max v t))
          B (reduce (fn [C F]
                      (if (or (run-crosses? k C q F) (run-crosses? m (get b m) (sorted-pair (get b k) C) F))
                        (let [[lo hi] (span (:outer F) k)] (case out :dec hi :inc lo))
                        C))
                    y g)]
      (when (case out :dec (and (< r t) (<= B t)) :inc (and (> r t) (>= B t)))
        B))))

(defn- turn-stems
  "Original: PCd."
  [a b c d]
  (let [[k m] (stems a)
        g (filterv pin? a)
        q (count g)
        r (turn-stem k b (first g) (second g) d)
        t (turn-stem m c (peek g) (get g (- q 2)) d)]
    (mapv (fn [v] (cond (and r (identical? v k)) (assoc v :coord r)
                        (and t (identical? v m)) (assoc v :coord t)
                        :else v))
          a)))

(defn- ahead?
  "Original: QCd."
  [a b]
  (let [b (get b (:axis a)) c (:inner-coord a)]
    (case (:outward a) :inc (> b (+ c 6)) :dec (< b (- c 6)))))

(defn- cross-stems
  "Original: RCd."
  [a b c]
  (let [[g k m] (stems a)]
    (if (and m g k (not= (:axis g) (:axis k)) (ahead? g c) (ahead? k b))
      (mapv (fn [q] (cond (identical? q g) (assoc q :coord (get c (:axis g)))
                          (identical? q k) (assoc q :coord (get b (:axis k)))
                          :else q))
            a)
      a)))

(defn- free-end-stem
  "Original: SCd."
  [a b c d g]
  (let [[m q r] (stems a)
        t (or m q)
        [v y B] (cond (and (:dir d) (not (:dir g))) [d g c]
                      (and (:dir g) (not (:dir d))) [g d b]
                      :else nil)]
    (if (and r t B
             (let [[da T] (span (:inner B) (other-axis (:axis t)))
                   ka (get v (other-axis (:axis t)))]
               (or (< ka da) (> ka T))))
      (let [b (:axis t)
            C (:coord t)
            [F K] (span (:inner B) b)
            N (cond (and (ahead? t y) (< F C) (< C K)) (get y b)
                    (not (ahead? t y)) (case (:outward t) :dec (min C (- F 48)) :inc (max C (+ K 48)))
                    :else C)]
        (if (= N C) a (mapv #(if (identical? % t) (assoc % :coord N) %) a)))
      a)))

(defn- dec-first?
  "Original: TCd."
  [axis outward]
  (case [axis outward]
    ([:y :dec] [:x :inc]) true
    ([:y :inc] [:x :dec]) false))

(defn- parallel-stems
  "Original: UCd."
  [a b c d g]
  (let [[m q k] (stems a)]
    (if (and k m q (= (:axis m) (:axis q)) (= (:outward m) (:outward q)))
      (let [r (:axis m) t (other-axis r)
            v (case (:outward m) :dec (min (:coord m) (:coord q)) :inc (max (:coord m) (:coord q)))
            y (fn [B C F]
                (if F
                  (let [K (:inner F) K (if K (and (:inner F) B (let [{:keys [x y width height]} (:inner F)]
                                                                (and (<= x (:x B)) (<= (:x B) (+ x width))
                                                                     (<= y (:y B)) (<= (:y B) (+ y height)))))
                                           K)]
                    (and (not K) (not (strictly-inside? C B)) (run-crosses? t (get B t) (sorted-pair (get B r) v) F)))
                  F))]
        (if (or (y d b c) (y g c b))
          a
          [(first a) (assoc m :coord v) (last a)]))
      a)))

(defn- outer-side
  "Original: VCd."
  [a b c]
  (let [[lo hi] (span (:outer a) b)] (case c :dec lo :inc hi)))

(defn- point-box
  "Original: WCd."
  [p]
  (let [a {:x (:x p) :y (:y p) :width 0 :height 0}]
    {:inner a :outer (assoc a :x (- (:x a) 48) :y (- (:y a) 48) :width (+ 0 (* 2 48)) :height (+ 0 (* 2 48)))}))

(defn- free-end-box
  "Original: XCd."
  [a b c d]
  (cond (and (:dir a) (not (:dir b))) (or d (point-box b))
        (and (:dir b) (not (:dir a))) (or c (point-box a))
        :else nil))

(defn- meet-stems
  "Original: YCd."
  [a b c d g]
  (let [k (fn [t v]
            (if (and t v)
              (let [y (:axis t) B (:outward t) C (:coord t)
                    F (outer-side v y (case B :dec :inc :inc :dec))]
                (if (case B :dec (< F C) :inc (> F C)) (assoc t :coord (/ (+ C F) 2)) t))
              t))
        [q r m] (stems a)]
    (cond (and m q r (not= q r)) [(first a) (k q c) (k r b) (last a)]
          (and m q (= q r)) (if-let [b (free-end-box d g b c)] [(first a) (k q b) (last a)] a)
          :else a)))

(defn- push-out
  "Original: ZCd."
  [a b]
  (let [[lo hi] (span (:outer b) (:axis a))]
    (case (:outward a) :inc (max (:coord a) hi) :dec (min (:coord a) lo))))

(defn- stem-crosses?
  "Original: $Cd."
  [a b c d]
  (let [g (:axis a) k (other-axis g)]
    (run-crosses? g (:coord a) (sorted-pair (get c k) (get d k)) b)))

(defn- stem-crosses-from?
  "Original: aDd."
  [a b c d]
  (let [g (:axis a)]
    (run-crosses? g (:coord a) (sorted-pair c (get d (other-axis g))) b)))

(defn- clear-stems
  "Original: bDd."
  [a b c d g]
  (let [q (fn [y] (filter #(and (pin? %) (= (:axis %) (:axis y))) a))
        m (fn [y B] (let [[C F] (sorted-pair (:inner-coord y) B)]
                      (some #(and (< C (:coord %)) (< (:coord %) F)) (q y))))
        k (fn [y B C F K N]
            (let [T (if B (if F (stem-crosses-from? y (update B :inner (fn [r] (assoc r :x (- (:x r) 6) :y (- (:y r) 6)
                                                                                      :width (+ (:width r) (* 2 6)) :height (+ (:height r) (* 2 6)))))
                                                    (:coord F) N)
                                F)
                        B)
                  da (if C (stem-crosses? y C d g) C)]
              (if (and y
                       (let [na (or T da)]
                         (and na
                              (not (and (= (:coord y) (get K (:axis y)))
                                        (let [ax (:axis F)]
                                          (case (:outward F) :inc (> (get N ax) (get K ax)) :dec (< (get N ax) (get K ax))))
                                        (not (stem-crosses? y C d g)))))))
                (if da
                  (if (seq (q y)) y (assoc y :coord (push-out y C)))
                  (let [ka (stem-short (:coord y) y (sorted-pair (get d (other-axis (:axis y))) (get g (other-axis (:axis y)))) [B] false)]
                    (if ka
                      (if (m y ka) y (assoc y :coord ka))
                      (if (seq (q y)) y (assoc y :coord (push-out y B))))))
                y)))
        [t v] (stems a)]
    (if (and t v (not= (:axis t) (:axis v)))
      (mapv (fn [y] (cond (identical? y t) (k t c b v g d)
                          (identical? y v) (k v b c t d g)
                          :else y))
            a)
      a)))

(defn- opposed-stems
  "Original: cDd."
  [a b c d g]
  (let [[m q k] (stems a)]
    (if (and k m q (= (:axis m) (:axis q)) (not= (:outward m) (:outward q)))
      (let [r (:axis m) t (other-axis r)
            v (mid (get d t) (get g t))
            y (sorted-pair (:coord m) (:coord q))
            k (blocking-edges t y [b c])
            B (gap-between t y [b c])
            C (let [[T N] (sort-by first (map #(span (:inner %) t) [b c]))]
                (- (first N) (second T)))
            F (cond (and (<= 0 C) (< C 16)) (let [N (free-edges t y [b c])] (if (seq N) (nearest v N) v))
                    (and B (<= (first B) v) (<= v (second B)) (not-any? #(run-crosses? t v y %) [b c])) v
                    (seq k) (nearest v k)
                    :else nil)
            K (fn [N T da]
                (if (and F
                         (let [ka (sorted-pair (get da t) F)]
                           (or (run-crosses? r (:coord N) ka T)
                               (let [[na ra] (span (:outer T) r)
                                     [wa za] (span (:outer T) t)]
                                 (and (or (<= F wa) (>= F za)) (< na (:coord N)) (< (:coord N) ra)
                                      (overlap? ka (span (:inner T) t)))))))
                  (assoc N :coord (push-out N T))
                  N))]
        (mapv (fn [N] (cond (identical? N m) (K m c d)
                            (identical? N q) (K q b g)
                            :else N))
              a))
      a)))

(defn- crossed-stems
  "Original: dDd."
  [a b c]
  (let [[g k m] (stems a)]
    (if (and m g k (= (:axis g) (:axis k)) (not= (:outward g) (:outward k))
             (case (:outward g) :inc (< (:inner-coord g) (:inner-coord k)) :dec (> (:inner-coord g) (:inner-coord k)))
             (case (:outward g) :inc (>= (:coord g) (:coord k)) :dec (<= (:coord g) (:coord k))))
      (let [q (:axis g) d (:inner-coord g) r (:inner-coord k)
            t [(first a) (semi-pin q (/ (+ d r) 2)) (last a)]
            v (abs (- r d))
            y (when (and b c)
                (let [[C B] (span (:inner b) (other-axis q))
                      [K F] (span (:inner c) (other-axis q))]
                  (max (- K B) (- C F))))]
        (if (or (>= v 32) (if y (< y 0) y) (if y (and (< y 16) (>= v 16)) y)) t a))
      a)))

(defn- side-around
  "Original: eDd."
  [a b c d g k]
  (let [m (other-axis (:axis a))
        [b0 q] (span (:outer b) m)
        r (cond (< c d) b0 (> c d) q (dec-first? (:axis a) (:outward a)) q :else b0)
        t (if (= r b0) q b0)]
    (if (and (if g (run-crosses? m r k g) g) (not (if g (run-crosses? m t k g) g))) t r)))

(defn- stem-pin-back
  "Original: gDd."
  [a b c d g k m]
  (when (and a k (not (:wrap-stem a)) (= (:axis a) (:axis k)))
    (let [q (other-axis (:axis a))
          r (sorted-pair (:coord a) (:coord k))
          t (get d q) v (get g q)
          y (if m (not (run-crosses? q (/ (+ t v) 2) r b)) m)
          go? (or (and (boolean (let [B (:coord k)]
                                   (when B
                                     (let [[C F] (span (:inner b) (:axis a))
                                           C (case (:outward a) :dec F :inc C)]
                                       (case (:outward a) :dec (> B (+ C 48)) :inc (< B (- C 48)))))))
                       (not y))
                  (and (= t v)
                       (case (:outward a) :dec (>= (:coord k) (:inner-coord a)) :inc (<= (:coord k) (:inner-coord a)))))]
      (when go? {:side (side-around a b v t c r)}))))

(defn- around-pinned
  "Original: hDd."
  [a b c d g]
  (let [k (fn [C F K N]
            (or (when (and C K (= (:axis K) N))
                  (let [T (:side C) K (:coord K)]
                    (when (< (abs (- T K)) 16)
                      (let [[F0 N1] (span (:outer F) N)] {:side (if (= T N1) F0 N1)}))))
                C))
        [q r] (stems a)
        t (filterv pin? a)
        m (filterv some-pin? a)
        v (first t) y (peek t) B (= 1 (count t))
        v (stem-pin-back q b c d g v B)
        d (stem-pin-back r c b g d y B)
        b (k v b (second t) (when q (other-axis (:axis q))))
        c (k d c (when (seq t) (peek (pop t))) (when r (other-axis (:axis r))))
        b (when b (semi-pin (other-axis (:axis q)) (:side b)))
        c (when c (semi-pin (other-axis (:axis r)) (:side c)))]
    (if-not (or b c)
      a
      (vec (concat [(first a)] (when q [q]) (when b [b]) m (when c [c]) (when r [r]) [(last a)])))))

(defn- level-stems
  "Original: iDd."
  [a b c d g]
  (let [[m q r] (stems a)]
    (if (and r m q (not (identical? m q)) (= (:axis m) (:axis q)) (= (:outward m) (:outward q))
             (let [B (other-axis (:axis m))] (<= (abs (- (get d B) (get g B))) 2)))
      (let [t (other-axis (:axis m))
            v (dec-first? (:axis m) (:outward m))
            y (fn [B] (let [[lo hi] (span (:outer B) t)] (if v hi lo)))
            k (if v (max (y b) (y c)) (min (y b) (y c)))]
        [(first a) m (semi-pin t k) q (last a)])
      a)))

;; ---------------------------------------------------------------------------
;; Turning the plan into runs

(defn- free-boxes
  "Original: jDd."
  [a b]
  (remove #(strictly-inside? % b) a))

(defn- nearer-outer
  "Original: kDd."
  [a b c]
  (let [[lo hi] (span (:outer a) b)]
    (if (<= (abs (- lo c)) (abs (- hi c))) lo hi)))

(defn- clear-coord
  "Original: lDd."
  [a b c d g k]
  (let [m (remove (fn [q] (some (fn [r] (crosses? b q d g [r] true)) a))
                  (outer-edges b a))]
    (if (seq m) (nearest c m) (nearer-outer k b c))))

(defn- first-runs
  "The runs from a free end to the first item. Original: mDd."
  [a b c d]
  (let [g (:axis b)
        k (item-coord b c)
        b (item->edge b g k)]
    (if (= k (get a g))
      [b]
      (let [m (other-axis g)
            q (get a m)
            c (when (nil? (:dir a)) (free-boxes d a))
            c (when (seq c) (first (filter (fn [r] (crosses? m q (get a g) k [r] true)) c)))]
        (if c
          [(auto-edge g (get a g)) (auto-edge m (clear-coord d m q (get a g) k c)) b]
          [(auto-edge m q) b])))))

(defn- end-coord
  "Original: nDd."
  [a b c d]
  (let [g (get b d)]
    (if (and a (strictly-inside? a b) (not (strictly-inside? a c)))
      (let [[lo hi] (span (:inner a) d)] (if (< (get c d) g) lo hi))
      g)))

(defn- middle-coord
  "Original: oDd."
  [a b c d]
  (let [g (get b d) k (get c d) [q m] (sorted-pair g k)]
    (if (< (- m q) 6)
      (/ (+ g k) 2)
      (clamp (mid (end-coord (first a) b c d) (end-coord (second a) c b d)) (+ q 3) (- m 3)))))

(defn- last-runs
  "The runs from point `a` (after a run on axis `b`) to end `c`.
  Original: pDd."
  [a b c d g]
  (let [m (:x c) q (:y c) r (:x a) t (:y a)
        v (when (nil? (:dir c)) (free-boxes d c))
        k (fn [y B C F] (when (seq v) (first (filter #(crosses? y B C F [%] true) v))))]
    (case b
      :x (if (= r m)
           []
           (if-let [a (k :y q r m)]
             [(auto-edge :y (clear-coord d :y q r m a)) (auto-edge :x m) (auto-edge :y q)]
             [(auto-edge :y q)]))
      :y (if (= t q)
           []
           (if-let [a (k :x m t q)]
             [(auto-edge :x (clear-coord d :x m t q a)) (auto-edge :y q) (auto-edge :x m)]
             [(auto-edge :x m)]))
      nil (cond (and (= r m) (= t q)) []
                (= r m) [(auto-edge :x m)]
                (= t q) [(auto-edge :y q)]
                (>= (abs (- m r)) (abs (- q t))) [(auto-edge :y t) (auto-edge :x (middle-coord g a c :x)) (auto-edge :y q)]
                :else [(auto-edge :x r) (auto-edge :y (middle-coord g a c :y)) (auto-edge :x m)]))))

(defn- follow
  "The point after runs `c` from `a` (after a run on axis `b`), and the
  last run's axis. Original: qDd."
  [a b c]
  (reduce (fn [[k _] g] (let [d (if (:x g) :x :y)] [(assoc k d (get g d)) d])) [a b] c))

(defn- merge-pair
  "Original: rDd."
  [a b]
  (reduce (fn [[g c] d]
            (let [k (get g d) m (get c d)]
              (if (and k m)
                (let [k (/ (+ k m) 2)] [(assoc g d k) (assoc c d k)])
                [g c])))
          [a b] [:x :y]))

(defn- drop-jogs
  "Without the short jogs between two runs within 2 of each other.
  Original: sDd."
  [a b c d]
  (if (or (empty? a) (= 1 (count a)))
    a
    (loop [g (rest a) k (first a) m [(first a)]]
      (let [q (first g) r (second g)]
        (if (nil? q)
          m
          (if (and r
                   (<= (abs (- (get k :x 0) (get r :x 0))) 2)
                   (<= (abs (- (get k :y 0) (get r :y 0))) 2)
                   (or (not (pinned? q)) (and (pinned? k) (pinned? r)))
                   (or (not d)
                       (and (pinned? k) (pinned? r))
                       (let [y (if (:x q) :x :y)
                             C (if (> (count m) 1) (peek (pop m)) b)
                             F (or (first (drop 2 g)) c)
                             C (get C y) B (get q y) y (get F y)]
                         (not (if C (if B (if y (< (* (- B C) (- y B)) 0) y) B) C)))))
            (let [[_ a] (merge-pair k r)
                  t (if (or (pinned? k) (pinned? r)) (dissoc a :c) a)]
              (recur (drop 2 g) t (conj (pop m) t)))
            (recur (rest g) q (conj m q))))))))

(defn- at-end?
  "Original: tDd."
  [a b]
  (let [c (if (:x a) :x :y)] (<= (abs (- (get a c) (get b c))) 2)))

(defn- without-untrimmed
  "The ends' objects dropped where the connector isn't trimmed at them,
  their centers then fixed. Original: wDd."
  [connector opts trim-at?]
  (let [{:keys [from-object to-object]} opts
        {:keys [from-rel to-rel]} (:data connector)
        k (or (nil? from-object) (trim-at? from-object to-object from-rel))
        b (or (nil? to-object) (trim-at? to-object from-object to-rel))
        fix (fn [m] (assoc (dissoc m :rel-axis :dir) :fixed-anchor true))]
    (cond-> opts
      (not k) (-> (assoc :from-object nil) (update :from-center fix))
      (not b) (-> (assoc :to-object nil) (update :to-center fix)))))

(defn route
  "The runs of elbow `connector` between `:from-center` and `:to-center` of
  `opts` (points with :x :y, and :dir and :rel-axis when attached off
  center), around `:from-object` and `:to-object`; `trim-at?` (RAd) tells
  whether an end is trimmed at its object. Original: zDd."
  [connector opts trim-at?]
  (let [b (without-untrimmed connector opts trim-at?)
        d (box (:from-object b))
        g (box (:to-object b))
        k (into [] (keep identity) [d g])
        m (:from-center b)
        c (:to-center b)
        a (-> (plan connector b [d g])
              (wrap-stems d g m c)
              (turn-stems m c k)
              (cross-stems m c)
              (free-end-stem d g m c)
              (parallel-stems d g m c)
              (meet-stems d g m c)
              (clear-stems d g m c)
              (crossed-stems d g)
              (opposed-stems d g m c))
        q (-> a (around-pinned d g m c) (level-stems d g m c) facing-stems (shorten-stems k))
        start (:pos (first q))
        end (:pos (last q))
        ends [d g]
        runs (loop [r (rest q) g [] t (:pos (first q)) v nil y nil B (first q)]
               (if-let [q (first r)]
                 (let [r (rest r)
                       [y C] (case (:kind q)
                               :endpoint [(last-runs t v (:pos q) k ends) nil]
                               (if (nil? v)
                                 [(first-runs t q r k) nil]
                                 (let [na (:axis q)
                                       y' (item-coord q r)
                                       B' (item->edge q na y')]
                                   (if (= v na)
                                     (let [K (other-axis na)
                                           da (or y {:base (get t K) :spans (+ (spans K r) 1) :perp-coords [(get t na)]})
                                           ra (sorted-pair (get t na) y')
                                           {za :base wa :spans Ba :perp-coords} da
                                           pair [B q]
                                           coord (settle (place t K r k ra za wa Ba pair y') t K r k ra za wa pair)]
                                       [[(auto-edge K coord) B'] (update da :perp-coords conj y')])
                                     [[B'] nil]))))
                       [t v] (follow t v y)]
                   (recur r (into g y) t v C q))
                 g))
        both-dirs? (boolean (when (:dir m) (:dir c)))]
    (loop [m runs k 3]
      (if (zero? k)
        m
        (let [d (drop-jogs m start end both-dirs?)
              d (if (and (>= (count d) 2) (at-end? (second d) start)) (vec (rest d)) d)
              d (if (and (>= (count d) 2) (at-end? (nth d (- (count d) 2)) end)) (vec (butlast d)) d)
              d (vec d)]
          (if (= m d) d (recur d (dec k))))))))

;; ---------------------------------------------------------------------------
;; Around routing: the ends' centers and the pinned runs. Original: QDd's
;; elbow branch with FDd, CDd and DDd.

(defn- end-edge
  "A pinned first or last run on the end's own axis stays; else it is
  pinned through the end. Original: EDd."
  [a b]
  (let [c (if (:x a) :x :y)]
    (if (= c (:rel-axis b)) a {c (get b c)})))

(defn- pin-ends
  "Original: FDd."
  [edges from-center to-center]
  (let [d (vec edges) g (count d)
        k (and (> g 0) (pinned? (nth d 0)))
        m (and (> g 1) (pinned? (nth d (dec g))))]
    (cond-> d
      k (update 0 end-edge from-center)
      m (update (dec g) end-edge to-center))))

(defn- route-points
  "Original: BDd."
  [edges from-center to-center]
  (conj (vec (reductions (fn [d g] (merge d (select-keys g [:x :y]))) (select-keys from-center [:x :y]) edges))
        (select-keys to-center [:x :y])))

(defn- used-length
  "The length of the route along pinned run `a`. Original: ADd."
  [a b]
  (let [d (if (:x a) :x :y) g (get a d) k (other-axis d)
        c (fn [m] (<= (abs (- (get m d) g)) 2))]
    (reduce + 0 (keep (fn [[B v]] (when (and (c B) (c v)) (abs (- (get B k) (get v k))))) (partition 2 1 b)))))

(defn- unused-pins
  "Original: CDd."
  [edges route from-center to-center]
  (let [g (route-points route from-center to-center)]
    (into #{} (filter #(and (pinned? %) (<= (used-length % g) 2))) edges)))

(defn routed-edges
  "The runs of `connector` (its :edges taken as the pinned ones) between
  the ends' centers, the pinned runs the route doesn't use dropped.
  Original: QDd's elbow branch (FDd, zDd, CDd, DDd)."
  [connector opts trim-at?]
  (let [{fc :from-center tc :to-center} opts
        edges (pin-ends (get-in connector [:data :edges]) fc tc)
        c0 (assoc-in connector [:data :edges] edges)
        r0 (route c0 opts trim-at?)
        unused (unused-pins edges r0 fc tc)]
    (if (empty? unused)
      r0
      (loop [g c0 a unused k r0 d (count edges)]
        (if (or (empty? a) (< d 0))
          (or k (route g opts trim-at?))
          (let [c (update-in g [:data :edges] #(vec (remove a %)))
                m (route c opts trim-at?)]
            (recur c (unused-pins (get-in c [:data :edges]) m fc tc) m (dec d))))))))

(defn- runs-key [e] (if (some? (:x e)) [:x (:x e)] [:y (:y e)]))

(defn merge-runs
  "Consecutive runs at the same coordinate made one, pinned if either was.
  Original: GBd."
  [edges]
  (reduce (fn [b c]
            (let [d (peek b)]
              (if (and d (= (runs-key d) (runs-key c)))
                (conj (pop b) (if (or (pinned? d) (pinned? c)) (dissoc c :c) c))
                (conj b c))))
          [] edges))

(defn baseline
  "The points of the path through `edges` from `from-center` to
  `to-center`, and the edges with :offset, the path length at their end
  (as the original measures it, by the larger of a segment's dx and dy).
  Original: QDd's loop with BBd and CBd."
  [edges from-center to-center]
  (let [add (fn [{:keys [path n len]} b]
              (let [d (peek path)]
                {:path (conj path b) :n (inc n)
                 :len (if d (+ len (max (abs (- (:x b) (:x d))) (abs (- (:y b) (:y d))))) 0)}))
        add-new (fn [m b c] (if (or (not= (:x b) (:x c)) (not= (:y b) (:y c))) (add m b) m))
        g (merge-runs (filter valid-edge? edges))
        m0 (add {:path [] :n 0 :len 0} from-center)]
    (loop [d (first g) g (rest g) m m0 q from-center out []]
      (if-let [t (first g)]
        (let [r (merge (select-keys q [:x :y]) d t)
              m (add-new m r q)]
          (recur t (rest g) m r (conj out (assoc d :offset (:len m)))))
        (let [q (add-new m to-center q)
              q (if (> 2 (:n q)) (add q to-center) q)]
          {:points (:path q)
           :edges (if d (conj out (assoc d :offset (:len q))) out)})))))
