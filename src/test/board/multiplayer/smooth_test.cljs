(ns board.multiplayer.smooth-test
  (:require [cljs.test :refer [deftest is testing]]
            [board.multiplayer.smooth :as smooth]))

(defn- dist [[ax ay] [bx by]] (js/Math.hypot (- ax bx) (- ay by)))

(defn- feed!
  "Samples of a pointer moving right at 1 unit/ms, sent every 50 ms from
  sender time 1000, arriving after 20 ms plus `jitter` (a fn of the index)."
  [connection n jitter]
  (doseq [i (range n)
          :let [t (+ 1000 (* 50 i))]]
    (smooth/push! connection :pos t [(* 50 i) 0] (+ t 20 (jitter i)))))

(defn- frames
  "What is drawn every 16 ms from local `from` to `to`."
  [connection from to]
  (for [at (range from to 16)] (smooth/value connection :pos at)))

(deftest a-jittery-pointer-is-drawn-smoothly-in-the-past
  (let [c "test-jitter"
        jitter (fn [i] (nth [0 35 5 30 0 40 10 25] (mod i 8)))]
    (smooth/forget! c)
    ;; Samples heard while drawing: each frame draws what is known by then.
    (let [drawn (for [at (range 1200 2000 16)]
                  (do (doseq [i (range 40)
                              :let [t (+ 1000 (* 50 i)) arrives (+ t 20 (jitter i))]
                              :when (and (<= arrives at) (> arrives (- at 16)))]
                        (smooth/push! c :pos t [(* 50 i) 0] arrives))
                      (smooth/value c :pos at)))
          xs (map first (remove nil? drawn))
          steps (map - (rest xs) xs)]
      (is (every? #(< -1 % 30) steps) (str "it moves forward, never jumping: " (vec steps)))
      (is (< (apply max steps) (* 2 (/ (reduce + steps) (count steps)))) "evenly")
      (is (< 30 (smooth/delay-of c) 150) "a buffer of about the time between samples and the jitter"))))

(deftest a-late-sample-is-waited-for-and-caught-up-with
  (let [c "test-late"]
    (smooth/forget! c)
    (feed! c 10 (constantly 0))
    (let [delay (smooth/delay-of c)
          ;; The last sample (x 450) is due at 1450 + 20 + delay: after it, it waits there.
          due (+ 1470 delay)
          at-due (first (smooth/value c :pos due))
          later (first (smooth/value c :pos (+ due 30)))]
      (is (<= 440 at-due later 450) "slows into the last sample, never past it")
      ;; The next sample comes late: no jump where it lands, then it goes on.
      (let [before (smooth/value c :pos (+ due 40))]
        (smooth/push! c :pos 1500 [500 0] (+ due 40))
        (is (< (dist before (smooth/value c :pos (+ due 40))) 0.001) "drawn where it was")
        (is (< 450 (first (smooth/value c :pos (+ due 80))) 500.001) "and on towards it")))))

(deftest a-pointer-that-stopped-comes-to-rest-where-it-stopped
  (let [c "test-stop"]
    (smooth/forget! c)
    (feed! c 10 (constantly 0))
    (let [rest-at (+ 1470 (smooth/delay-of c) 1000)]
      (is (= [450 0] (mapv js/Math.round (smooth/value c :pos rest-at))))
      (is (not (smooth/moving? c :pos rest-at)) "and frames stop"))))

(deftest a-leap-or-a-return-is-drawn-at-once
  (let [c "test-leap"]
    (smooth/forget! c)
    (feed! c 10 (constantly 0))
    (testing "after a second without samples: from where it is now"
      (smooth/push! c :pos 3000 [5000 5000] 3020)
      (is (= [5000 5000] (smooth/value c :pos 5000))))
    (testing "the pointer left and came back"
      (smooth/end! c :pos)
      (smooth/push! c :pos 3050 [0 0] 3070)
      (is (= [0 0] (smooth/value c :pos 3070))))))

;; ---------------------------------------------------------------------------
;; No rubber band: what is drawn stays on the path the sender drew. Played back
;; frame by frame (16 ms), with samples heard as they arrive.

(defn- play
  "Draws `samples` ([t [x y] arrives]…) frame by frame from local `from` to `to`."
  [c samples from to]
  (smooth/forget! c)
  (vec (for [at (range from to 16)]
         (do (doseq [[t v arrives] samples
                     :when (and (<= arrives at) (> arrives (- at 16)))]
               (smooth/push! c :pos t v arrives))
             (smooth/value c :pos at)))))

(defn- jitter [i] (nth [0 22 4 17 0 30 9 13 26 3] (mod i 10)))

(defn- drag
  "A pointer sampled every `every` ms from sender time 1000 along `path` (a fn of
  ms since the start to [x y]) for `ms`, arriving after 20 ms and the jitter."
  [path ms every]
  (vec (for [i (range (inc (quot ms every)))
             :let [dt (* i every) t (+ 1000 dt)]]
         [t (path dt) (+ t 20 (jitter i))])))

(defn- backwards
  "How far the drawn x ever goes back (the path only goes forward)."
  [drawn]
  (let [xs (map first (remove nil? drawn))]
    (reduce max 0 (map (fn [a b] (- a b)) xs (rest xs)))))

(deftest a-pointer-that-stops-does-not-overshoot-or-spring-back
  (testing "at full speed, then still (the sender sends nothing more)"
    (let [drawn (play "test-stop-hard" (drag (fn [ms] [(* 1.5 (min ms 396)) 0]) 396 18) 1000 2200)
          xs (map first (remove nil? drawn))]
      (is (<= (apply max xs) 594.5) (str "never past where it stopped: " (apply max xs)))
      (is (< (backwards drawn) 0.5) (str "never back: " (backwards drawn)))
      (is (= 594 (js/Math.round (first (peek drawn)))))))
  (testing "slowing down to a stop"
    (let [ease (fn [ms] (let [u (/ (min ms 500) 500)] [(* 600 (- 1 (* (- 1 u) (- 1 u) (- 1 u)))) 0]))
          drawn (play "test-stop-ease" (drag ease 500 18) 1000 2200)
          xs (map first (remove nil? drawn))]
      (is (<= (apply max xs) 600.5) (str "never past where it stopped: " (apply max xs)))
      (is (< (backwards drawn) 0.5) (str "never back: " (backwards drawn))))))

(deftest a-pointer-that-pauses-and-goes-on-does-not-spring
  (let [path (fn [ms] [(cond (< ms 300) (* 1.2 ms) (< ms 450) 360 :else (+ 360 (* 1.2 (- ms 450)))) 0])
        samples (remove (fn [[t]] (< 1300 t 1450)) (drag path 800 18))
        drawn (play "test-pause" samples 1000 2400)]
    (is (< (backwards drawn) 0.5) (str "never back: " (backwards drawn)))))

(deftest a-late-sample-holds-rather-than-guesses
  ;; Samples 10–14 come 120 ms late (a stall), all at once.
  (let [samples (map-indexed (fn [i [t v arrives]] [t v (if (<= 10 i 14) (max arrives (+ 1000 (* 18 14) 140)) arrives)])
                             (drag (fn [ms] [(* 1.5 ms) 0]) 600 18))
        drawn (play "test-stall" samples 1000 2200)]
    (is (< (backwards drawn) 0.5) (str "never back: " (backwards drawn)))
    (is (<= (apply max (map first (remove nil? drawn))) 900.5))))

(deftest a-corner-is-not-rounded-outward
  ;; Right, then straight down: x never goes past the corner.
  (let [path (fn [ms] (if (< ms 300) [(* 1.5 ms) 0] [450 (* 1.5 (- ms 300))]))
        drawn (play "test-corner" (drag path 600 18) 1000 2200)]
    (is (<= (apply max (map first (remove nil? drawn))) 450.5)
        (str "x stays within the corner: " (apply max (map first (remove nil? drawn)))))
    (is (>= (apply min (map second (remove nil? drawn))) -0.5) "and y never goes up")))

(deftest after-a-pause-it-goes-on-as-soon-as-the-hand-does
  ;; Still for 230 ms (nothing sent), then on: drawn as far behind as before the pause,
  ;; not after playing the pause back.
  (let [path (fn [ms] [(if (< ms 300) (* 1.2 ms) (+ 360 (* 1.2 (max 0 (- ms 530))))) 0])
        samples (remove (fn [[t]] (< 1300 t 1530)) (drag path 800 18))
        c "test-pause-lag"
        drawn (play c samples 1000 2400)
        starts (first (keep-indexed (fn [i [x]] (when (and x (> x 361) (> (+ 1000 (* 16 i)) 1500)) (+ 1000 (* 16 i)))) drawn))]
    (is (<= starts (+ 1530 20 (smooth/delay-of c) 40))
        (str "goes on at " starts ", due about " (+ 1530 20 (smooth/delay-of c))))))
