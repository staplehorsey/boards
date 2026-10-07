(ns items.url-opts-test
  (:require [cljs.test :refer [deftest is]]
            [items.url.opts :as opts]))

;; Links the original wrote for the view of a board (Copy link to board position).
(deftest the-original-links-read
  (is (= {:vw {:x 0 :y 0 :width 1440 :height 952}} (opts/decode "5QtYEQ3Nz4jB7jEWb")))
  (is (= {:vw {:x 360 :y 238 :width 720 :height 476}} (opts/decode "2Ux7TurymNsRSwg5uWzX"))))

(deftest the-links-are-written-as-the-original-writes-them
  (is (= "5QtYEQ3Nz4jB7jEWb" (opts/encode {:vw {:x 0 :y 0 :width 1440 :height 952}})))
  (is (= "2Ux7TurymNsRSwg5uWzX" (opts/encode {:vw {:x 360 :y 238 :width 720 :height 476}}))))

(deftest numbers-round-trip
  (doseq [vw [{:x -100 :y 5000 :width 1.5 :height 99999}
              {:x -1 :y 63 :width 64 :height -2048}]]
    (is (= {:vw vw} (opts/decode (opts/encode {:vw vw}))))))

(deftest what-is-not-options-reads-as-nothing
  (is (nil? (opts/decode nil)))
  (is (nil? (opts/decode "0OIl")))
  (is (nil? (opts/decode "abc"))))

;; "Open in presentation mode": the original writes it as (:p true).
(deftest presentation-links
  (is (= "9kGbMz9Kzt" (opts/encode {:presentation? true})))
  (is (= {:presentation? true} (opts/decode "9kGbMz9Kzt")))
  (is (nil? (opts/encode {}))))
