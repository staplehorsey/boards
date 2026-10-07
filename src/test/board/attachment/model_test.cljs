(ns board.attachment.model-test
  (:require [board.attachment.model :as model]
            [cljs.test :refer [deftest is]]))

(defn- picture
  ([rect] (picture rect nil))
  ([rect data]
   {:data (merge {:object-type :attachment :rect rect :size {:width 200 :height 120}
                  :attachment {:mime-type "image/png" :state :completed
                               :metadata {:natural-size {:width 200 :height 120}}}}
                 data)}))

(deftest the-frame-grows-the-rect-and-leaves-it-again
  (let [o (picture {:x 720 :y 476 :width 200 :height 120})
        framed (model/with-frame o true)]
    (is (true? (get-in framed [:data :style :frame])))
    (is (= {:x 712 :y 468 :width 216 :height 136} (get-in framed [:data :rect])))
    (is (= framed (model/with-frame framed true)) "already on: nothing changes")
    (let [off (model/with-frame framed false)]
      (is (false? (get-in off [:data :style :frame])))
      (is (= {:x 720 :y 476 :width 200 :height 120} (get-in off [:data :rect]))))))

(deftest scaling-to-100-keeps-the-top-left-corner
  (let [o (picture {:x 720 :y 476 :width 276 :height 166})]
    (is (false? (model/at-100? o)))
    (is (= {:x 720 :y 476 :width 200 :height 120} (get-in (model/scaled-to-100 o) [:data :rect])))
    (is (true? (model/at-100? (model/scaled-to-100 o))))
    (is (= {:x 712 :y 468 :width 216 :height 136}
           (get-in (model/scaled-to-100 (model/with-frame o true)) [:data :rect]))
        "a framed one keeps its frame around the picture")))

(deftest a-turned-picture-has-its-sides-swapped
  (let [o (picture {:x 760 :y 436 :width 120 :height 200} {:angle 90})]
    (is (= {:width 120 :height 200} (model/natural-picture-size o)))
    (is (true? (model/at-100? o)))))

(deftest flipping-mirrors-as-it-looks
  (is (true? (get-in (model/flipped (picture {:x 0 :y 0 :width 1 :height 1})) [:data :flip-h])))
  (is (false? (get-in (model/flipped (model/flipped (picture {:x 0 :y 0 :width 1 :height 1}))) [:data :flip-h])))
  (is (true? (get-in (model/flipped (picture {:x 0 :y 0 :width 1 :height 1} {:angle 90})) [:data :flip-v]))
      "a picture on its side is mirrored in its other axis"))
