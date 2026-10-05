(ns board.flowchart.shape.model
  "Turning shapes. Original: board.flowchart.shape.model (cYm, sTe;
  main.js:256266, 468292)."
  (:require [board.object.model :as model]))

(defmulti rotate-angle-clockwise
  "A shape turned a quarter turn, as its tool turns it. Original: cYm."
  (fn [object] (get-in object [:data :shape-type])))

(defmethod rotate-angle-clockwise :default [object] (model/turned object))

(defmethod rotate-angle-clockwise :triangle [object]
  ;; Original: sTe, the text sits in the wide part.
  (let [object (model/turned object)
        [align valign] (case (get-in object [:data :angle] 0)
                         180 [:center :top]
                         90 [:left :center]
                         270 [:right :center]
                         [:center :bottom])]
    (-> object
        (assoc-in [:data :style :text-align] align)
        (assoc-in [:data :style :vertical-align] valign))))
