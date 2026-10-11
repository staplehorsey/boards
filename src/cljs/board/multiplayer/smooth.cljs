(ns board.multiplayer.smooth
  "Other people's motion, drawn smoothly (docs/REALTIME.md).

  Presence arrives in bursts: each client sends at most every 50 ms, a
  busy room's server gathers it into a frame per tick (50 ms), and the network adds
  jitter and the odd stall. Drawn as it arrives, a cursor or a dragged
  object jumps 5–10 times a second, stands still in between, and lurches
  after a stall. Here each connection's samples (stamped with the sender's
  clock, `t`) are kept as tracks and played back slightly in the past:

  - the clock: `off`, arrival minus sender time, its least over the last
    samples (the sender's clock and the quickest trip); a sample is due at
    its `t` + `off` + `delay`;
  - the jitter buffer: `delay` is the time between samples (their median
    while moving) plus how late samples have come (the 90th percentile of
    arrival - t - off), within [30, 400] ms;
  - between samples: a cubic Hermite spline with Catmull-Rom tangents
    (the samples' times as its parameter), so curves stay curves;
  - after the last sample, when the next is late: dead reckoning, the last
    velocity carried on and damped (it comes to rest within ~100 ms);
  - corrections: when a sample arrives, the jump it would make (from the
    prediction, or from a change of the clock or the buffer) is kept as an
    offset that fades out over ~60 ms instead of being drawn at once; only
    a real jump (the pointer leaving the board and coming back, or a leap of more
    than `snap-distance`) is drawn as one;
  - a sender sends only what changes: when no sample follows for a while
    (twice the time between samples), it has stopped, and the prediction
    eases back to its last sample.

  A track is one connection's one kind of motion: its pointer (:pos), the
  delta of the objects it moves (:move), its view (:view, for following).
  `value` is what to draw now. Frames run (requestAnimationFrame) only
  while something is in motion: `on-frame!` registers who draws.")

;; ---------------------------------------------------------------------------
;; Clocks: one per connection, shared by its tracks so that a cursor and the
;; objects it drags stay together.

(def ^:private window 60)
(def ^:private min-delay 30)
(def ^:private max-delay 400)
(def ^:private settle-ms 60)
(def ^:private extrapolate-ms 60)
(def snap-distance
  "A correction larger than this (board units) is drawn as a jump."
  1200)
(def ^:private still-ms
  "A track silent this long (or four times the time between samples) was still:
  it stayed where it was until a sample-time before its next sample."
  250)

(defonce ^:private clocks (js/Map.))
(defonce ^:private tracks (js/Map.))

(defn now [] (js/performance.now))

(defn- clock [connection]
  (or (.get clocks connection)
      (let [c #js {:offs #js [] :excess #js [] :dts #js [] :gap 50 :lastT nil :off nil :delay 80}]
        (.set clocks connection c)
        c)))

(defn- percentile [^js xs q]
  (let [s (.sort (.slice xs) (fn [a b] (- a b)))]
    (aget s (min (dec (.-length s)) (js/Math.floor (* q (.-length s)))))))

(defn- push-ring! [^js a x]
  (.push a x)
  (when (> (.-length a) window) (.shift a)))

(declare running)

;; When this client's main thread last ran (a frame began, a message was handled):
;; a message handled long after may have come any time since (see `received`).
(defonce ^:private last-free (atom nil))

(defn- received
  "When a sample stamped `t`, handled at `at`, most likely came off the network.
  Messages wait for the main thread: while frames run, a message handled more
  than a frame after the thread was last free came while it was busy (drawing
  a long frame, most often the very motion it plays back), so as early as then,
  or when its trip at the quickest would have brought it. Measured at `at`, a
  busy client would take its own slowness for the network's jitter and buffer
  for it, drawing everything later (and the next frame, as late as the message,
  is drawn after it anyway)."
  [^js c t at]
  (let [free @last-free]
    (if (and @running free (< free at) (> (- at free) 20) (.-off c))
      (min at (max free (+ t (.-off c))))
      at)))

(defn- heard!
  "A sample stamped `t` (sender ms) handled at `at` (local ms) on `connection`'s clock."
  [^js c t handled]
  (let [at (received c t handled)
        o (- at t)]
    (push-ring! (.-offs c) o)
    (let [off (reduce min (array-seq (.-offs c)))]
      (set! (.-off c) off)
      (push-ring! (.-excess c) (- o off)))
    (when-let [last-t (.-lastT c)]
      (let [dt (- t last-t)]
        ;; (The time between samples while it moves: a pause isn't a rate.)
        (when (and (pos? dt) (< dt 500))
          (push-ring! (.-dts c) dt)
          (set! (.-gap c) (percentile (.-dts c) 0.5)))))
    (set! (.-lastT c) t)
    (set! (.-delay c) (-> (+ (.-gap c) (percentile (.-excess c) 0.9) 8)
                          (max min-delay) (min max-delay)))))

(defn- sender-time
  "The sender's time drawn now (local `at`)."
  [^js c at]
  (- at (.-off c) (.-delay c)))

;; ---------------------------------------------------------------------------
;; Tracks

(defn- key-of [connection kind] (str connection "|" (name kind)))

(defn- hermite
  "Position at time `t` between samples i and i+1 of `s` ([[t v]…])."
  [^js s i t]
  (let [[t1 v1] (aget s i)
        [t2 v2] (aget s (inc i))
        [t0 v0] (if (pos? i) (aget s (dec i)) [t1 v1])
        [t3 v3] (if (< (+ i 2) (.-length s)) (aget s (+ i 2)) [t2 v2])
        h (- t2 t1)
        u (if (pos? h) (/ (- t t1) h) 1)
        u2 (* u u) u3 (* u2 u)
        h00 (+ (* 2 u3) (* -3 u2) 1) h10 (+ u3 (* -2 u2) u)
        h01 (+ (* -2 u3) (* 3 u2)) h11 (- u3 u2)
        tangent (fn [pa pb ta tb] (if (> tb ta) (* h (/ (- pb pa) (- tb ta))) 0))]
    (mapv (fn [k]
            (let [m1 (tangent (nth v0 k) (nth v2 k) t0 t2)
                  m2 (tangent (nth v1 k) (nth v3 k) t1 t3)]
              (+ (* h00 (nth v1 k)) (* h10 m1) (* h01 (nth v2 k)) (* h11 m2))))
          (range (count v1)))))

(defn- evaluate
  "A track's position at sender time `t`, without the correction."
  [^js tr t]
  (let [s (.-samples tr) n (.-length s)]
    (cond
      (zero? n) nil
      (<= t (first (aget s 0))) (second (aget s 0))
      (>= t (first (aget s (dec n))))
      ;; Late: the last velocity, damped (dead reckoning).
      (let [[tl vl] (aget s (dec n))]
        (if (and (> n 1) (not (.-ended tr)))
          (let [[tp vp] (aget s (- n 2))
                dt (- tl tp)
                ahead (- t tl)
                ;; Long after the next sample was due, it most likely stopped there: back to it.
                stale (+ 40 (* 2 (.-gap (.-clock tr))))
                back (max 0 (- 1 (/ (max 0 (- ahead stale)) 150)))
                reach (* back extrapolate-ms (- 1 (js/Math.exp (- (/ ahead extrapolate-ms)))))]
            (if (and (pos? dt) (< dt 250))
              (mapv (fn [a b] (+ b (* (/ (- b a) dt) reach))) vp vl)
              vl))
          vl))
      :else
      (let [i (loop [i (- n 2)] (if (and (pos? i) (< t (first (aget s i)))) (recur (dec i)) i))]
        (hermite s i t)))))

(defn- distance [a b] (js/Math.sqrt (reduce + (map (fn [x y] (* (- x y) (- x y))) a b))))

(defn- shown
  "What track `tr` draws at local time `at`."
  [^js tr at]
  (let [c (.-clock tr)
        p (evaluate tr (sender-time c at))
        err (.-err tr)]
    (when p
      ;; (Faded out once frames stop for it, so that it rests exactly where the samples say.)
      (if (and err (< (- at (.-errAt tr)) (* 5 settle-ms)))
        (let [f (js/Math.exp (- (/ (- at (.-errAt tr)) settle-ms)))]
          (mapv (fn [x e] (+ x (* e f))) p err))
        p))))

(defn push!
  "Sample `v` (a vector of numbers) of `connection`'s `kind`, stamped `t` by
  its sender (nil: when it arrived), arrived at `at`."
  [connection kind t v at]
  (let [c (clock connection)
        t (if (number? t) t at)
        k (key-of connection kind)
        ^js tr (or (.get tracks k)
                   (let [tr #js {:samples #js [] :clock c :err nil :errAt 0 :ended false :kind kind}]
                     (.set tracks k tr)
                     tr))
        s (.-samples tr)
        n (.-length s)
        last-t (when (pos? n) (first (aget s (dec n))))]
    (cond
      ;; Out of order (an older frame): dropped.
      (and last-t (<= t last-t)) nil
      ;; A fresh start (the pointer came back, another move): nothing to glide from.
      (or (.-ended tr) (zero? n))
      (do (heard! c t at)
          (set! (.-samples tr) #js [[t v]])
          (set! (.-ended tr) false)
          (set! (.-err tr) nil))
      :else
      (let [before (shown tr at)
            gap (.-gap c)]
        (heard! c t at)
        ;; After a silence, the motion starts from where it rested, a sample-time before.
        (when (> (- t last-t) (max still-ms (* 4 gap)))
          (.push s [(- t gap) (second (aget s (dec n)))]))
        (.push s [t v])
        ;; Only what is still to be drawn, and a little before it, is kept.
        (let [keep-from (- (sender-time c at) 500)]
          (while (and (> (.-length s) 4) (< (first (aget s 1)) keep-from)) (.shift s)))
        (let [after (evaluate tr (sender-time c at))
              err (when (and before after) (mapv - before after))]
          (if (and err (< (distance before after) snap-distance))
            (do (set! (.-err tr) err) (set! (.-errAt tr) at))
            (set! (.-err tr) nil)))))))

(defn end!
  "`connection`'s `kind` stopped (its pointer left, its move ended): what is
  buffered still plays out, then it holds its last value."
  [connection kind]
  (when-let [^js tr (.get tracks (key-of connection kind))]
    (let [at (now)
          before (shown tr at)]
      (set! (.-ended tr) true)
      ;; A prediction past the last sample is given back smoothly too.
      (let [after (evaluate tr (sender-time (.-clock tr) at))]
        (when (and before after (< 0.01 (distance before after) snap-distance))
          (set! (.-err tr) (mapv - before after))
          (set! (.-errAt tr) at))))))

(defn forget!
  "`connection` is gone: its tracks and its clock with it."
  [connection]
  (.delete clocks connection)
  (doseq [k (vec (es6-iterator-seq (.keys tracks)))]
    (when (.startsWith k (str connection "|")) (.delete tracks k))))

(defn forget-all! []
  (.clear clocks)
  (.clear tracks))

(defn value
  "What to draw now of `connection`'s `kind`: a vector, or nil."
  ([connection kind] (value connection kind (now)))
  ([connection kind at]
   (some-> (.get tracks (key-of connection kind)) (shown at))))

(defn last-value
  "The last sample heard of `connection`'s `kind` (where it comes to rest)."
  [connection kind]
  (when-let [^js tr (.get tracks (key-of connection kind))]
    (let [s (.-samples tr)] (when (pos? (.-length s)) (second (aget s (dec (.-length s))))))))

(defn moving?
  "Whether `connection`'s `kind` still changes on screen at local time `at`:
  samples still to play, a prediction running, or a correction fading."
  ([connection kind] (moving? connection kind (now)))
  ([connection kind at]
   (when-let [^js tr (.get tracks (key-of connection kind))]
     (let [s (.-samples tr) n (.-length s)]
       (and (pos? n)
            (or (< (sender-time (.-clock tr) at) (+ (first (aget s (dec n))) (if (.-ended tr) 0 (+ 190 (* 2 (.-gap (.-clock tr)))))))
                (and (.-err tr) (< (- at (.-errAt tr)) (* 5 settle-ms)))))))))

(defn delay-of
  "How far in the past `connection` is drawn (ms), for tests and the record."
  [connection]
  (some-> (.get clocks connection) .-delay))

;; ---------------------------------------------------------------------------
;; Frames: while something moves, every animation frame each registered
;; drawer is called with the frame's time; one that answers truthy wants
;; more frames. `kick!` starts the frames (a sample arrived).

(defonce ^:private drawers (atom {}))
(defonce ^:private running (atom false))

(defn on-frame!
  "Calls `(f at)` every frame while frames run (nil `f`: no more)."
  [k f]
  (if f (swap! drawers assoc k f) (swap! drawers dissoc k)))

(defn- frame [_]
  (let [at (now)
        _ (reset! last-free at)
        more (reduce-kv (fn [more _ f] (or (try (f at) (catch :default e (js/console.error e) nil)) more)) false @drawers)]
    (if more
      (js/requestAnimationFrame frame)
      (reset! running false))))

(defn kick!
  "Makes sure frames run (they stop by themselves once nothing moves)."
  []
  (when-not @running
    (reset! running true)
    (js/requestAnimationFrame frame)))

(defn any-moving?
  "Whether any track of `kind` still moves at `at`."
  [kind at]
  (some (fn [k] (let [[c kd] (.split k "|")] (and (= kd (name kind)) (moving? c kind at))))
        (es6-iterator-seq (.keys tracks))))

(defn clocks-now
  "{connection {:delay :off :gap :excess}} of the clocks (`:excess`: the samples' lateness, sorted), for tests and the record."
  []
  (into {} (map (fn [[k ^js c]] [k {:delay (.-delay c) :off (.-off c) :gap (.-gap c) :excess (vec (sort (array-seq (.-excess c))))}]))
        (es6-iterator-seq (.entries clocks))))

(defn handled!
  "This client's main thread is free again (a message was just handled)."
  []
  (reset! last-free (now)))

(defn sender-now
  "The sender time of `connection` drawn at local `at` (nil before it was heard)."
  [connection at]
  (when-let [^js c (.get clocks connection)]
    (when (.-off c) (sender-time c at))))
