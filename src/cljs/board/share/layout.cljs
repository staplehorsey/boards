(ns board.share.layout
  "Where an exported image's content lies, and where the Boards mark goes.
  Original: the rect of yRf (main.js:280007) with the frame choices XQf and
  YQf (280038-280044), and WQf's size (280027)."
  (:require [board.frame.model :as frame]
            [board.object.model :as object-model]
            [geom.rect :as rect]))

(defn- frame? [object] (= :frame (get-in object [:data :object-type])))

(defn object-bounds
  "The rect an exported object adds to the image. Only the frames exported alone
  (`frames?`) choose it: a frame's content rect inside its screen with
  `content-only?` (XQf, where only the objects without a parent count besides
  it), else its own rect (YQf). Everything else has its full rect (wJ)."
  [{:keys [content-only? frames?]} object]
  (cond
    content-only? (cond (frame? object) (frame/content-rect object)
                        (some? (get-in object [:data :parent-object-id])) nil
                        :else (object-model/full-rect object))
    (and frames? (frame? object)) (get-in object [:data :rect])
    :else (object-model/full-rect object)))

(defn watermark-size
  "The mark's size when the content is `content` and the mark's image is
  `mark` wide and high: 3% of the larger of the content's shorter side and 400
  high."
  [content mark]
  (let [h (* 0.03 (max (min (:width content) (:height content)) 400))]
    {:width (* (:width mark) (/ h (:height mark))) :height h}))

(defn watermark-layout
  "The image's rect and the mark's rect, for content `content` and a mark whose
  image is `mark` ({:width :height}): the mark sits under the content's left
  edge, in a margin of 6% of that size around the content that the mark's own
  band adds to at the bottom."
  [content mark]
  (let [unit (max (min (:width content) (:height content)) 400)
        size (watermark-size content mark)
        gap (* 0.03 unit)
        margin (* 0.06 unit)
        placed (assoc size :x (:x content) :y (+ (rect/bottom content) gap))
        wide (assoc content :width (max (:width content) (:width size)))]
    {:rect (rect/outset wide {:left margin :top margin :right margin :bottom (+ (:height size) (* 2 gap))})
     :mark placed}))

(defn plain-rect
  "The image's rect without the mark: the content plus `margin` on every side,
  which is 0 for the frames' content only export and 8 otherwise."
  [content content-only?]
  (let [m (if content-only? 0 8)]
    (rect/outset content {:left m :top m :right m :bottom m})))
