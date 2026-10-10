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

(deftest a-late-sample-is-predicted-and-the-correction-fades
  (let [c "test-late"]
    (smooth/forget! c)
    (feed! c 10 (constantly 0))
    (let [delay (smooth/delay-of c)
          ;; The last sample (x 450) is due at 1450 + 20 + delay: after it, the motion carries on.
          due (+ 1470 delay)
          at-due (first (smooth/value c :pos due))
          later (first (smooth/value c :pos (+ due 30)))]
      (is (> later at-due) "carried on past the last sample")
      (is (< later (+ 450 60)) "but not far")
      ;; The next sample comes late: no jump where it lands.
      (let [before (smooth/value c :pos (+ due 40))]
        (smooth/push! c :pos 1500 [500 0] (+ due 40))
        (is (< (dist before (smooth/value c :pos (+ due 40))) 0.001) "drawn where it was")))))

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
