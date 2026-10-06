(ns board.wireframe.element.editor
  "How a component's text is edited in place: at the component's size, and,
  for the components with several options, each option where it is drawn.
  Original: the editor's layout of a component's blocks at their :text-rect."
  (:require [board.editor.views :as editor-views]
            [board.wireframe.element.kit :as kit]))

(def ^:private option-types [:w-tabs :w-group :w-dropdown])

(defn- several? [object]
  (> (count (remove #(= :title (:tag %)) (vals (get-in object [:data :content])))) 1))

(doseq [t option-types]
  (defmethod editor-views/text-style t [object]
    {:font-size (kit/text-size object) :line-height (str (kit/line-height object) "px") :align :left
     :padding {:top 0 :right 0 :bottom 0 :left 0}})

  (defmethod editor-views/block-box t [object block]
    (when (several? object)
      (let [{rx :x ry :y} (get-in object [:data :rect])
            {:keys [x y width height]} (:text-rect block)]
        (when x
          {:left (- x rx) :top (- y ry) :width width :height height})))))
