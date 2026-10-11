(ns bench.motion
  "Replays recorded human pointer motion through others' playback
  (board.multiplayer.smooth), as a watcher would see it, and scores it.

    npx shadow-cljs compile motion-bench
    node target/bench/motion.cjs <trace files or folders…> [--interval 16] [--stamp send|sample]

  Traces: SapiMouse (browser, ms: `client timestamp,button,state,x,y`) and the
  Balabit Mouse Dynamics Challenge (remote desktop, s: `record timestamp,client
  timestamp,button,state,x,y`); neither is in the repository (docs/REALTIME.md,
  round 4, says where they are).

  The sender: pointer events at their recorded times, sent as the app sends them
  (items.realtime.state/send-presence!: a leading and trailing throttle of
  `--interval` ms, each message stamped when sent, or with `--stamp sample` when
  its position was sampled). The network: per link, a base delay and jitter
  (in order, as TCP) and bursts (all held, then let go). The watcher: a frame
  every 16.7 ms, messages handled as they arrive.

  Scored per link, against the true path (the recorded one, as far in the past as
  fits best):
  - overshoot: at each stop (still for 100 ms after a move of 40 px or more), how
    far the drawn pointer goes past it along the way it came while the true one
    rests there, beyond the furthest the true one went itself in the 100 ms before (p95 and max, px; and the share of stops overshot by more than 2 px);
  - arrive: how long after the true pointer stops the drawn one is within 2 px of
    the stop and stays (ms, median and p95), minus the lag;
  - off: the distance from the true path around then (p95, px); back: frames
    going against it;
  - err: the distance from the true position at the lag (mean, p95), and jerk."
  (:require [board.multiplayer.smooth :as smooth]
            [clojure.string :as str]))

(def fs (js/require "fs"))
(def path (js/require "path"))

;; ---------------------------------------------------------------------------
;; Traces

(defn- parse-trace
  "[[t x y]…] (ms, px) of the pointer moves of a trace file, in time order."
  [file]
  (let [lines (str/split-lines (.readFileSync fs file "utf8"))
        header (str/split (first lines) #",")
        balabit? (= "record timestamp" (first header))
        [ti xi yi si] (if balabit? [1 4 5 3] [0 3 4 2])]
    (->> (rest lines)
         (keep (fn [l]
                 (let [c (str/split l #",")]
                   (when (> (count c) yi)
                     (let [t (js/parseFloat (nth c ti)) x (js/parseFloat (nth c xi)) y (js/parseFloat (nth c yi))]
                       (when (and (js/isFinite t) (js/isFinite x) (js/isFinite y) (< x 65000) (< y 65000)
                                  (contains? #{"Move" "Drag"} (nth c si)))
                         [(if balabit? (* 1000 t) t) x y]))))))
         ;; (Same-time events: the last.)
         (partition-by first)
         (map last)
         vec)))

(defn- files-in [p]
  (if (.isDirectory (.statSync fs p))
    (mapcat #(files-in (.join path p %)) (sort (js->clj (.readdirSync fs p))))
    [p]))

;; ---------------------------------------------------------------------------
;; Sender, network

(defn- rng [seed]
  (let [s (atom seed)]
    (fn [] (swap! s #(mod (+ (* % 1103515245) 12345) 2147483648)) (/ @s 2147483648))))

(defn- send-times
  "The messages the throttle sends: [[stamp x y]…]."
  [trace interval stamp]
  (loop [events trace sent-at -1e9 timer nil latest nil out (transient [])]
    (let [[e & more] events]
      (cond
        ;; The trailing send is due before the next event.
        (and timer (or (nil? e) (>= (first e) timer)))
        (recur events timer nil nil (conj! out [(if (= stamp :sample) (first latest) timer) (nth latest 1) (nth latest 2)]))
        (nil? e) (persistent! out)
        (>= (- (first e) sent-at) interval)
        (recur more (first e) nil nil (conj! out e))
        :else (recur more sent-at (or timer (+ sent-at interval)) e out)))))

(def links
  {"lan" {:base 2 :jitter 3 :burst-every 0 :burst-ms 0}
   "50" {:base 25 :jitter 15 :burst-every 0 :burst-ms 0}
   "150" {:base 75 :jitter 40 :burst-every 3000 :burst-ms 150}})

(defn- arrivals
  "[[stamp x y arrives]…] over `link`, in order."
  [msgs {:keys [base jitter burst-every burst-ms]} rand]
  (loop [msgs msgs prev 0 out (transient [])]
    (if-let [[t x y] (first msgs)]
      (let [d (+ base (* jitter (- (js/Math.log (- 1 (* 0.95 (rand)))))))
            a (+ t d)
            a (if (and (pos? burst-every) (< (mod t burst-every) burst-ms)) (max a (+ (- t (mod t burst-every)) burst-ms d)) a)
            a (max a prev)]
        (recur (rest msgs) a (conj! out [t x y a])))
      (persistent! out))))

;; ---------------------------------------------------------------------------
;; Playback

(defn- play
  "What a watcher draws each frame: [[at [x y] play]…] (`play`: the sender time drawn)."
  [msgs]
  (smooth/forget! "bench")
  (let [t0 (nth (first msgs) 3) t1 (+ 600 (nth (peek msgs) 3))]
    (loop [at t0 msgs msgs out (transient [])]
      (if (> at t1)
        (persistent! out)
        (let [[due later] (split-with #(<= (nth % 3) at) msgs)]
          (doseq [[t x y a] due] (smooth/push! "bench" :pos t [x y] a))
          (recur (+ at (/ 1000 60)) later
                 (if-let [v (smooth/value "bench" :pos at)] (conj! out [at v (smooth/sender-now "bench" at)]) out)))))))

;; ---------------------------------------------------------------------------
;; Scores

(defn- at-time
  "The true position at `t` (linear between events)."
  [^js ts trace t]
  (let [n (count trace)]
    (cond
      (<= t (first (nth trace 0))) (rest (nth trace 0))
      (>= t (first (nth trace (dec n)))) (rest (nth trace (dec n)))
      :else (let [i (loop [lo 0 hi (dec n)] (if (> (- hi lo) 1) (let [m (quot (+ lo hi) 2)] (if (<= (aget ts m) t) (recur m hi) (recur lo m))) lo))
                  [ta xa ya] (nth trace i) [tb xb yb] (nth trace (inc i))
                  f (if (= ta tb) 0 (/ (- t ta) (- tb ta)))]
              [(+ xa (* f (- xb xa))) (+ ya (* f (- yb ya)))]))))

(defn- dist [[ax ay] [bx by]] (js/Math.hypot (- ax bx) (- ay by)))
(defn- pct [xs q] (if (seq xs) (let [s (vec (sort xs))] (nth s (min (dec (count s)) (js/Math.floor (* q (count s)))))) js/NaN))
(defn- mean [xs] (if (seq xs) (/ (reduce + xs) (count xs)) js/NaN))

(defn- stops
  "The stops: [rest-start rest-end [x y] [ux uy]], still for 100 ms after a move of 40 px or more."
  [trace]
  (let [n (count trace)]
    (loop [i 1 out []]
      (if (>= i n)
        out
        (let [[t x y] (nth trace i)
              [tn] (if (< (inc i) n) (nth trace (inc i)) [(+ t 1e9)])
              ;; Still from here: the next event 100 ms or more later, or within 1 px for 100 ms.
              still-to (loop [j (inc i)] (if (and (< j n) (< (dist (rest (nth trace j)) [x y]) 1)) (recur (inc j)) j))
              rest-end (if (< still-to n) (first (nth trace still-to)) (+ t 1000))
              back (loop [j i] (if (and (pos? j) (> (first (nth trace j)) (- t 150))) (recur (dec j)) j))
              [_ bx by] (nth trace back)
              d (dist [x y] [bx by])]
          (if (and (>= (- rest-end t) 100) (>= d 40) (> tn t))
            (recur still-to (conj out [t rest-end [x y] [(/ (- x bx) d) (/ (- y by) d)]]))
            (recur (inc i) out)))))))

(defn- score [trace drawn]
  (let [ts (into-array (map first trace))
        truth #(at-time ts trace %)
        lag (apply min-key (fn [d] (mean (map (fn [[at p]] (dist p (truth (- at d)))) (take-nth 3 drawn))))
                   (range 0 600 5))
        errs (mapv (fn [[at p]] (dist p (truth (- at lag)))) drawn)
        ;; (Against the true path at the very time drawn: what the playback makes of the samples.)
        perrs (mapv (fn [[_ p tt]] (dist p (truth tt))) drawn)
        sts (stops trace)
        proj (fn [q p u] (+ (* (- (first q) (first p)) (first u)) (* (- (second q) (second p)) (second u))))
        ;; (Past the furthest the hand itself went, around then: people overshoot and come back too.)
        ;; (Drawn while the hand rests there (the drawn time at or past the stop), against the
        ;; furthest the hand itself went in the 100 ms before: people overshoot and come back too.)
        shoot-at (for [[s e p u] sts
                       :let [own (reduce max 0 (for [[t x y] trace :when (<= (- s 100) t e)] (proj [x y] p u)))
                             over (reduce max 0 (for [[_ q tt] drawn :when (<= s tt e)] (proj q p u)))]]
                   [(- over own) s p])
        shoot (map #(max 0 (first %)) shoot-at)
        arrive (for [[s e p] sts
                     :let [in (for [[at q] drawn :when (<= (+ s lag -200) at (+ e lag))] [at (dist q p)])
                           settled (reduce (fn [acc [at d]] (if (> d 2) nil (or acc at))) nil in)]
                     :when settled]
                 (- settled s lag))
        acc (map (fn [[_ a] [_ b] [_ c]] (dist [(+ (first a) (- (first c)) (* -2 (- (first b) (first c)))) (+ (second a) (- (second c)) (* -2 (- (second b) (second c))))] [0 0]))
                 drawn (rest drawn) (drop 2 drawn))
        back (count (filter (fn [[[t0 a] [t1 b]]]
                              (let [q0 (truth (- t0 lag 60)) q1 (truth (+ (- t1 lag) 60))
                                    dir [(- (first q1) (first q0)) (- (second q1) (second q0))]
                                    l (dist dir [0 0])]
                                (and (> l 1) (< (/ (+ (* (- (first b) (first a)) (first dir)) (* (- (second b) (second a)) (second dir))) l) -0.5))))
                            (partition 2 1 drawn)))]
    {:lag lag :err (mean errs) :err95 (pct errs 0.95) :perr95 (pct perrs 0.95) :stops (count sts)
     :over-at (vec (take 3 (reverse (sort-by first shoot-at))))
     :over95 (pct shoot 0.95) :over (reduce max 0 shoot) :over2 (if (seq shoot) (/ (count (filter #(> % 2) shoot)) (count shoot)) 0)
     :arrive50 (pct arrive 0.5) :arrive95 (pct arrive 0.95)
     :jerk (js/Math.sqrt (mean (map #(* % %) acc))) :back back :frames (count drawn)}))

;; ---------------------------------------------------------------------------

(defn- r1 [x] (/ (js/Math.round (* 10 x)) 10))

(defn main [& args]
  (let [opts (into {} (keep (fn [[k v]] (when (str/starts-with? k "--") [(subs k 2) v]))) (partition 2 1 args))
        files (->> args (remove #(str/starts-with? % "--")) (remove (set (vals opts))) (mapcat files-in) (filter #(re-find #"(csv|session_\d+)$" %)))
        limit (js/parseInt (get opts "limit" "1000000"))
        interval (js/parseFloat (get opts "interval" "16"))
        stamp (keyword (get opts "stamp" "send"))
        traces (->> files (map parse-trace) (filter #(> (count %) 50)) (take limit)
                    ;; (At most 60 s of each, from its start.)
                    (map (fn [tr] (let [t0 (ffirst tr)] (filterv #(< (first %) (+ t0 60000)) tr)))))]
    (when-let [i (get opts "debug")]
      (let [tr (nth traces (js/parseInt i)) at (js/parseFloat (get opts "debug-at"))
            msgs (arrivals (send-times tr interval stamp) (get links (get opts "links" "lan")) (rng 7))]
        (doseq [[t x y a] msgs :when (< (- at 400) t (+ at 400))] (println "msg" t x y "arrives" (r1 a)))
        (doseq [[f [x y] tt] (play msgs) :when (< (- at 400) tt (+ at 400))] (println "frame" (r1 f) "play" (r1 tt) "at" (r1 x) (r1 y)))))
    (println (count traces) "traces," (reduce + (map count traces)) "events; interval" interval "ms, stamped at" (name stamp))
    (doseq [[link-name link] (sort-by key links)
            :when (or (nil? (get opts "links")) (some #{link-name} (str/split (get opts "links") #",")))]
      (let [rand (rng 7)
            scores (vec (for [[i tr] (map-indexed vector traces)]
                          (let [s (score tr (play (arrivals (send-times tr interval stamp) link rand)))]
                            (when (and (get opts "verbose") (> (:over s) 2))
                              (println "  trace" i (nth files i) "overshoot max" (r1 (:over s)) "at" (:over-at s)))
                            s)))
            all-over (mapcat (fn [s] [(:over95 s)]) scores)
            agg (fn [k f] (r1 (f (remove js/isNaN (map k scores)))))]
        (println (str "link " link-name ": lag " (agg :lag #(pct % 0.5))
                      " err " (agg :err mean) "/" (agg :err95 #(pct % 0.5)) " (at the playhead p95 " (agg :perr95 #(pct % 0.5)) ")"
                      " | overshoot p95 " (agg :over95 #(pct % 0.5)) " (worst trace " (agg :over95 #(reduce max 0 %)) ")"
                      " max " (agg :over #(pct % 0.5)) " stops overshot >2px " (r1 (* 100 (mean (map :over2 scores)))) "%"
                      " | arrive " (agg :arrive50 #(pct % 0.5)) "/" (agg :arrive95 #(pct % 0.5)) " ms"
                      " | back " (agg :back #(reduce + %)) " jerk " (agg :jerk mean)
                      " | " (reduce + (map :stops scores)) " stops"))))))
