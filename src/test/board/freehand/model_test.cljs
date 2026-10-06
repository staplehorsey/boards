(ns board.freehand.model-test
  (:require ["/geom/unipath.js" :as unipath]
            [board.freehand.model :as model]
            [cljs.test :refer [deftest is testing]]))

(defn- through [points]
  (.fromPoints unipath/Unipath (clj->js (mapv (fn [[x y]] {:x x :y y}) points)) false))

(defn- walk
  "Points every `step` px along the polyline through `corners`."
  [corners step]
  (vec (cons (first corners)
             (mapcat (fn [[[x0 y0] [x1 y1]]]
                       (let [n (max 1 (js/Math.round (/ (js/Math.hypot (- x1 x0) (- y1 y0)) step)))]
                         (for [i (range 1 (inc n))] [(+ x0 (* (- x1 x0) (/ i n))) (+ y0 (* (- y1 y0) (/ i n)))])))
                     (partition 2 1 corners)))))

(defn- circle [cx cy r n]
  (vec (for [i (range (inc n))] (let [a (* 2 js/Math.PI (/ i n))] [(+ cx (* r (js/Math.cos a))) (+ cy (* r (js/Math.sin a)))]))))

(deftest detects-shapes
  (testing "a rough rectangle is taken for a rectangle"
    (let [shape (model/detect-shape (through (walk [[500 300] [700 305] [702 420] [498 418] [503 298]] 12)))]
      (is (some? shape))
      (is (.-closed ^js shape))
      (is (= 4 (.-segmentCount ^js shape)))))
  (testing "a circle is taken for an ellipse"
    (let [shape (model/detect-shape (through (circle 700 450 80 48)))]
      (is (some? shape))
      (is (= 4 (.-segmentCount ^js shape)))
      (is (< (js/Math.abs (- 160 (.-width (.-bounds ^js shape)))) 1))))
  (testing "a straight stroke is taken for a line"
    (let [shape (model/detect-shape (through (walk [[800 300] [1000 420]] 12)))]
      (is (some? shape))
      (is (= 2 (.-segmentCount ^js shape)))
      (is (not (.-closed ^js shape)))))
  (testing "a scribble is left alone"
    (is (nil? (model/detect-shape (through (walk [[1100 300] [1250 330] [1180 450] [1120 380] [1260 470]] 12)))))))

(deftest stroke-rects-are-whole-numbers
  (let [{:keys [x y width height]} (:rect (model/stroke-object-data (walk [[500 300] [650.5 410.25] [719 320]] 7) :pen :blue :light :outline))]
    (is (every? #(= % (js/Math.round %)) [x y width height]))))
