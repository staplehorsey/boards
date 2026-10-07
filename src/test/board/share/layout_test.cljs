(ns board.share.layout-test
  (:require [board.share.layout :as l]
            [cljs.test :refer [deftest is]]))

(defn- obj [type rect & [parent]]
  {:item-type :object :data (cond-> {:object-type type :rect rect} parent (assoc :parent-object-id parent))})

(deftest a-frame-exported-alone-has-its-own-rect-or-its-content-rect
  (let [f (obj :frame {:x 0 :y 0 :width 400 :height 892} nil)]
    (is (= {:x 0 :y 0 :width 400 :height 892} (l/object-bounds {:frames? true} f)))
    (is (= {:x 0 :y 0 :width 400 :height 892} (l/object-bounds {:frames? true :content-only? false} f)))
    ;; the content rect is a frame's rect inside its screen insets (a plain frame has none)
    (is (= {:x 0 :y 0 :width 400 :height 892} (l/object-bounds {:content-only? true :frames? true} f)))))

(deftest content-only-leaves-out-what-has-a-parent
  (let [child (obj :sticky {:x 10 :y 10 :width 100 :height 100} "f")]
    (is (nil? (l/object-bounds {:content-only? true :frames? true} child)))
    (is (some? (l/object-bounds {:frames? true} child)))))

(deftest the-margin
  (is (= {:x -8 :y -8 :width 116 :height 116} (l/plain-rect {:x 0 :y 0 :width 100 :height 100} false)))
  (is (= {:x 0 :y 0 :width 100 :height 100} (l/plain-rect {:x 0 :y 0 :width 100 :height 100} true))))

(deftest the-mark-goes-under-the-content
  (let [{:keys [rect mark]} (l/watermark-layout {:x 0 :y 0 :width 1000 :height 800} {:width 200 :height 50})]
    ;; 3% of 800 is 24 high; the mark keeps its proportions
    (is (= 24 (:height mark)))
    (is (= 96 (:width mark)))
    (is (= 0 (:x mark)))
    (is (= (+ 800 24) (:y mark)))
    ;; 6% of 800 around the content, and the mark's band below it
    (is (= -48 (:x rect)))
    (is (= -48 (:y rect)))
    (is (= 1096 (:width rect)))
    (is (= (+ 800 48 24 48) (:height rect)))))

(deftest small-content-sizes-the-mark-from-400
  (let [{:keys [mark]} (l/watermark-layout {:x 0 :y 0 :width 100 :height 100} {:width 100 :height 100})]
    (is (= 12 (:height mark)))))
