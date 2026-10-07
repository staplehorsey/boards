(ns board.resize.model-test
  (:require [board.resize.model :as resize]
            [cljs.test :refer [deftest is]]))

(def ^:private anchor-rendered resize/anchor-rendered)

(defn- obj [type rect] {:data {:object-type type :rect rect}})
(defn- rect-of [o] (get-in o [:data :rect]))

;; Original: the end of m7b (Lq against the sides opposite the handle).
(deftest content-larger-than-the-resized-rect-keeps-the-opposite-edge
  (let [new-rect {:x 100 :y 100 :width 50 :height 40}
        rendered (obj :text {:x 100 :y 100 :width 50 :height 90})]
    (is (= {:x 100 :y 50 :width 50 :height 90}
           (rect-of (anchor-rendered rendered new-rect {:horiz :center :vert :top})))
        "dragged by the top, the bottom edge stays")
    (is (= {:x 100 :y 100 :width 50 :height 90}
           (rect-of (anchor-rendered rendered new-rect {:horiz :center :vert :bottom})))
        "dragged by the bottom, the top edge stays")
    (is (= {:x 100 :y 75 :width 50 :height 90}
           (rect-of (anchor-rendered rendered new-rect {:horiz :right :vert :bottom :symmetric? true})))
        "resized about the center, the center stays")))

(deftest from-the-left-the-right-edge-stays
  (let [new-rect {:x 100 :y 100 :width 30 :height 40}
        rendered (obj :text {:x 100 :y 100 :width 80 :height 40})]
    (is (= {:x 50 :y 100 :width 80 :height 40}
           (rect-of (anchor-rendered rendered new-rect {:horiz :left :vert :center}))))))

(deftest rects-that-fit-and-self-sized-objects-are-left-alone
  (let [r {:x 5 :y 5 :width 30 :height 30}]
    (is (= r (rect-of (anchor-rendered (obj :text r) r {:horiz :left :vert :top}))))
    (is (= {:x 0 :y 0 :width 90 :height 90}
           (rect-of (anchor-rendered (obj :group {:x 0 :y 0 :width 90 :height 90}) r {:horiz :left :vert :top})))
        "a group fits its children")))

;; Original: h7b/g7b with the content minimum, and dUe.
(deftest a-rect-grows-to-its-content-minimum-against-the-opposite-edges
  (let [r {:x 100 :y 100 :width 20 :height 20} min {:width 60 :height 40}]
    (is (= {:x 60 :y 100 :width 60 :height 40}
           (resize/with-content-min r min {:horiz :left :vert :bottom}))
        "from the left the right edge stays, from the bottom the top")
    (is (= {:x 100 :y 80 :width 60 :height 40}
           (resize/with-content-min r min {:horiz :right :vert :top}))
        "from the top the bottom edge stays")
    (is (= {:x 80 :y 90 :width 60 :height 40}
           (resize/with-content-min r min {:horiz :right :vert :bottom :symmetric? true}))
        "symmetric: about the center")
    (is (= {:x 100 :y 100 :width 20 :height 40}
           (resize/with-content-min r {:width 60 :height 40} {:horiz :center :vert :bottom}))
        "a side that isn't moved keeps its size")
    (is (= r (resize/with-content-min r nil {:horiz :left :vert :top})))))

(deftest only-resizes-from-the-left-or-top-have-a-content-minimum
  (is (resize/from-left-or-top? {:horiz :left :vert :bottom}))
  (is (resize/from-left-or-top? {:horiz :right :vert :top}))
  (is (resize/from-left-or-top? {:horiz :right :vert :bottom :symmetric? true}))
  (is (not (resize/from-left-or-top? {:horiz :right :vert :bottom})))
  (is (not (resize/from-left-or-top? {:horiz :center :vert :bottom}))))

(deftest content-fits-within-a-pixel
  (is (resize/fits? {:width 50 :height 20} {:width 51 :height 21}))
  (is (not (resize/fits? {:width 50 :height 20} {:width 52 :height 20})))
  (is (resize/fits? {:width 1 :height 1} nil)))
