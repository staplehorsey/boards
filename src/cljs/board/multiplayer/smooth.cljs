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
  - the playhead: what is drawn is the path at `play`, a sender time that
    runs at the local clock's pace and is steered, not set, towards its
    due time (`t` - `off` - `delay` = now): a little faster when behind, a
    little slower when ahead, so a change of the clock or the buffer bends the
    pace instead of moving what is drawn. It never runs past the newest
    sample: when the next is late it slows into the last one and waits there,
    and catches up once it comes. Nothing is guessed past what was sent, so
    nothing is drawn where the sender never was, and nothing springs back
    (a guess carried on past a stop and taken back is a rubber band);
  - between samples: a monotone cubic Hermite spline (Fritsch–Butland
    tangents, the samples' times as its parameter): curves stay curves, and
    between two samples each coordinate stays between theirs, so a stop or a
    corner is never rounded outward;
  - corrections: a sample that changes the curve under the playhead (its
    tangent there) is kept as an offset that fades out over ~40 ms; a real
    jump (the pointer leaving the board and coming back, or a leap of more
    than `snap-distance`) is drawn as one;
  - a sender sends only what changes: the playhead stops at the last sample
    until the next.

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
(def ^:private settle-ms 40)
(def ^:private catch-up-ms
  "The playhead's pace is 1 + (how far behind it is) / this: 60 ms behind runs
  30% fast, so a change of the buffer is taken up within a few hundred ms."
  200)
(def ^:private jump-ms
  "Further behind than this (a pause, a hidden tab), the playhead jumps to its time."
  250)
(def ^:private arrive-ms
  "Within this of the newest sample, the playhead slows into it (exponentially)."
  12)
(def snap-distance
  "A correction larger than this (board units) is drawn as a jump."
  1200)
(def ^:private still-ms
  "A track silent this long (or three times the time between samples) was still:
  it stayed where it was until a sample-time before its next sample. (A sender
  sends while it moves, every frame or every tick: a longer silence is a pause,
  and a pause drawn as slow motion creeps off before the hand did.)"
  60)

(defonce ^:private clocks (js/Map.))
(defonce ^:private tracks (js/Map.))

(defn now [] (js/performance.now))

(defn- clock [connection]
  (or (.get clocks connection)
      (let [c #js {:offs #js [] :excess #js [] :dts #js [] :gap 50 :lastT nil :off nil :delay 80 :play nil :playAt nil}]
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

(defn- due
  "The sender time due to be drawn at local `at`."
  [^js c at]
  (- at (.-off c) (.-delay c)))

(defn- sender-time
  "The sender's time drawn at local `at`: the playhead, moved on to `at`.
  Asked again for an earlier `at`, it answers where it is (it never goes back)."
  [^js c at]
  (let [target (due c at)
        newest (.-lastT c)
        play (.-play c)]
    (cond
      (nil? play) (do (set! (.-play c) (min target newest)) (set! (.-playAt c) at))
      (> at (.-playAt c))
      (let [dt (- at (.-playAt c))
            behind (- target play)
            next (if (> behind jump-ms)
                   target
                   (let [pace (-> (+ 1 (/ behind catch-up-ms)) (max 0.25) (min 1.75))
                         room (max 0 (- newest play))]
                     ;; (Never past its time when behind: after a frame-less while, it lands on it.)
                     (cond-> (+ play (min (* dt pace) (* room (- 1 (js/Math.exp (- (/ dt arrive-ms)))))))
                       (>= behind 0) (min target))))]
        ;; (Within half a millisecond of the newest sample, it is there.)
        (set! (.-play c) (max play (if (< (- newest next) 0.5) newest (min next newest))))
        (set! (.-playAt c) at)))
    (.-play c)))

;; ---------------------------------------------------------------------------
;; Tracks

(defn- key-of [connection kind] (str connection "|" (name kind)))

(defn- slope [[ta va] [tb vb] k] (if (> tb ta) (/ (- (nth vb k) (nth va k)) (- tb ta)) 0))

(defn- tangent
  "Fritsch–Butland: the slope at sample i of `s` along coordinate k, 0 at a turn
  (so nothing is drawn past a sample), the one-sided slope at the ends."
  [^js s i k]
  (let [n (.-length s)
        before (when (pos? i) (slope (aget s (dec i)) (aget s i) k))
        after (when (< (inc i) n) (slope (aget s i) (aget s (inc i)) k))]
    (cond
      (nil? before) (or after 0)
      (nil? after) before
      (or (zero? before) (zero? after) (neg? (* before after))) 0
      :else (let [h0 (- (first (aget s i)) (first (aget s (dec i))))
                  h1 (- (first (aget s (inc i))) (first (aget s i)))
                  w1 (+ (* 2 h1) h0) w2 (+ h1 (* 2 h0))]
              (/ (+ w1 w2) (+ (/ w1 before) (/ w2 after)))))))

(defn- hermite
  "Position at time `t` between samples i and i+1 of `s` ([[t v]…])."
  [^js s i t]
  (let [[t1 v1] (aget s i)
        [t2 v2] (aget s (inc i))
        h (- t2 t1)
        u (if (pos? h) (/ (- t t1) h) 1)
        u2 (* u u) u3 (* u2 u)
        h00 (+ (* 2 u3) (* -3 u2) 1) h10 (+ u3 (* -2 u2) u)
        h01 (+ (* -2 u3) (* 3 u2)) h11 (- u3 u2)]
    (mapv (fn [k]
            (+ (* h00 (nth v1 k)) (* h10 h (tangent s i k))
               (* h01 (nth v2 k)) (* h11 h (tangent s (inc i) k))))
          (range (count v1)))))

(defn- evaluate
  "A track's position at sender time `t`, without the correction: the first
  sample before it, the last after it."
  [^js tr t]
  (let [s (.-samples tr) n (.-length s)]
    (cond
      (zero? n) nil
      (<= t (first (aget s 0))) (second (aget s 0))
      (>= t (first (aget s (dec n)))) (second (aget s (dec n)))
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

(defn- skip-idle!
  "The playhead waited at the newest sample (nothing more had come), and a
  sample after a silence came: the wait is not owed. It moves on to where the
  new motion starts (`from`, sender time) or its due time, whichever is first,
  rather than playing the pause back."
  [^js c waiting? from at]
  (when waiting?
    (set! (.-play c) (max (.-play c) (min from (due c at))))
    (set! (.-playAt c) at)))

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
        last-t (when (pos? n) (first (aget s (dec n))))
        ;; (Whether the playhead had played all there was, on every track of this clock.)
        waiting? (and (.-play c) (.-lastT c) (do (sender-time c at) (>= (.-play c) (.-lastT c))))]
    (cond
      ;; Out of order (an older frame): dropped.
      (and last-t (<= t last-t)) nil
      ;; A fresh start (the pointer came back, another move): nothing to glide from.
      (or (.-ended tr) (zero? n))
      (do (heard! c t at)
          (skip-idle! c waiting? t at)
          (set! (.-samples tr) #js [[t v]])
          (set! (.-ended tr) false)
          (set! (.-err tr) nil))
      :else
      (let [before (shown tr at)
            gap (.-gap c)]
        (heard! c t at)
        ;; After a silence, the motion starts from where it rested, a sample-time before.
        (when (> (- t last-t) (max still-ms (* 3 gap)))
          (.push s [(- t gap) (second (aget s (dec n)))])
          (skip-idle! c waiting? (- t gap) at))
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
    (set! (.-ended tr) true)))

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
  samples still to play, or a correction fading."
  ([connection kind] (moving? connection kind (now)))
  ([connection kind at]
   (when-let [^js tr (.get tracks (key-of connection kind))]
     (let [s (.-samples tr) n (.-length s)]
       (and (pos? n)
            (or (< (sender-time (.-clock tr) at) (first (aget s (dec n))))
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
