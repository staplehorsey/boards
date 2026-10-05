(ns board.guides.state.measure
  "Measuring: with only alt held, the distances between the one selected
  object and the object under the pointer. Original:
  board.guides.state.measure (ZKg, bLg, cLg; main.js:308151-308250,
  489836-489846).
  The original also leaves measuring off while a plan note is expanded
  (Wqf), which isn't ported."
  (:require [board.hover.state]
            [board.input.state]
            [board.object.state.moving]
            [board.pointer.state.busy]
            [board.selection.state]
            [board.viewport.state]
            [geom.rect :as rect]
            [red.keyboard]
            [uni.flow :as flow]))

(flow/reg-sub ::measuring?
              ;; Original: ZKg.
              (fn [{:keys [alt-down? top-hover-object-id selected-object-ids input-active? moving?]} _vk]
                (and alt-down?
                     top-hover-object-id
                     (= 1 (count selected-object-ids))
                     (not= (first selected-object-ids) top-hover-object-id)
                     (not input-active?)
                     (not moving?)))
              (fn [vk]
                {:alt-down? [:red.keyboard/specific-keys-down? #{"alt"}]
                 :top-hover-object-id [:board.hover.state/top-hover-object-id vk]
                 :selected-object-ids [:board.selection.state/selected-object-ids vk]
                 :input-active? [:board.input.state/input-active?]
                 :moving? [:board.object.state.moving/moving-objects?]}))

(def ^:private axes
  "The main axis, the cross axis, and the main and cross sides."
  [[:x :y rect/left rect/right rect/top rect/bottom]
   [:y :x rect/top rect/bottom rect/left rect/right]])

(defn- side-pairs
  "Which sides of the selected rect `g` measure to which of the hovered
  rect `k`: the facing sides when they're apart, else the sides that are
  not lined up."
  [g k lo hi]
  (cond
    (<= (hi g) (lo k)) [[hi lo]]
    (>= (lo g) (hi k)) [[lo hi]]
    :else (let [ka (<= (hi g) (hi k))
                na (>= (lo g) (lo k))]
            (cond-> []
              (or ka (not na)) (conj [hi hi])
              (or na (not ka)) (conj [lo lo])))))

(defn guides
  "The measurements from rect `g` to rect `k`: {:pos1 :pos2 :pos3 :length},
  pos3 ending a dashed line to `k` when the two don't overlap across.
  Original: bLg."
  [g k]
  (when (and g k)
    (filter (comp pos? :length)
            (for [[main cross lo hi cross-lo cross-hi] axes
                  [f1 f2] (side-pairs g k lo hi)]
              (let [across? (= (> (cross-hi g) (cross-lo k)) (< (cross-lo g) (cross-hi k)))
                    c (if across?
                        (let [[_ a b _] (sort [(cross-lo g) (cross-hi g) (cross-lo k) (cross-hi k)])]
                          (/ (+ a b) 2))
                        (cross (rect/center g)))
                    pos1 {main (f1 g) cross c}
                    pos2 {main (f2 k) cross c}]
                {:pos1 pos1
                 :pos2 pos2
                 ;; As in the original, which end of `k` is compared on the
                 ;; main axis.
                 :pos3 (when-not across? {main (f2 k) cross (if (< c (lo k)) (cross-lo k) (cross-hi k))})
                 :length (js/Math.abs (- (main pos1) (main pos2)))})))))

(flow/reg-sub ::guides
              (fn [{:keys [selected-object hover-object]} _vk]
                (guides (get-in selected-object [:data :rect]) (get-in hover-object [:data :rect])))
              (fn [vk]
                {:selected-object [:board.selection.state/single-selected-object vk]
                 :hover-object [:board.hover.state/top-hover-object vk]}))

(flow/reg-sub ::any-viewport-measuring?
              ;; Original: cLg over the viewports.
              (fn [db]
                (boolean (some #(flow/sub db ::measuring? %) (flow/sub db :board.viewport.state/all-viewport-keys)))))

(flow/reg-multi-sub-input :board.pointer.state.busy/busy-operations ::measuring [::any-viewport-measuring?])
