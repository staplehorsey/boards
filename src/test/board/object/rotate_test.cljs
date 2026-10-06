(ns board.object.rotate-test
  (:require [cljs.test :refer [deftest is]]
            [board.object.render :as render]
            [geom.paper :as paper]))

(deftest cylinder-padding-follows-angle
  ;; The reference pads a cylinder turned a quarter turn on the side its cap went to.
  (let [o {:data {:object-type :shape :shape-type :cylinder :angle 90 :rect {:x 822 :y 330 :width 120 :height 160}}}]
    (is (= {:right 48 :left 12} (render/content-padding o)))
    (is (= {:bottom 24 :top 12} (render/content-padding (assoc-in o [:data :angle] 180))))))

(deftest brace-turns-about-its-centre
  (let [o {:data {:object-type :shape :shape-type :left-brace :angle 270 :rect {:x 486 :y 366 :width 168 :height 94}}}
        segs (paper/segments-of (render/shape-path o))]
    ;; The reference's brace opening upwards: first point at the top-left corner, exact quarter turn.
    (is (= [486 366] (get-in (vec segs) [0 0])))
    (is (= 0 (get-in (vec segs) [0 1 0])))))
