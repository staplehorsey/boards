(ns board.hover.views
  "The outline of the object under the pointer. Original: board.hover.views
  (RMg, PMg, object-hover** OMg) with the highlight path (R5) and the
  object's outline path (ADc/yDc); main.js:206628-206641, 309005-309024,
  489997-490038.
  TODO(port): comment highlights (JMg), the placeholder's would-be parent (LMg), moving
  objects' would-be parent (MMg), and hovering inside groups (NMg)."
  (:require [board.hover.state :as hover]
            [geom.paper :as paper]
            [uni.core :refer [css]]
            [board.tool.state]
            [uni.flow :refer [<sub]]))

(defn outline-path
  "The object's outline as SVG path data. Original: ADc/yDc."
  [object]
  (let [{:keys [outline-path path rect]} (:data object)]
    (or outline-path
        (some-> path (paper/path-data 2))
        (when-let [{:keys [x y width height]} rect]
          (str "M" x "," y "h" width "v" height "h" (- width) "z")))))

(defn highlight
  "Original: R5 (not interactive)."
  [object d]
  [:path {:fill :none :data-wc "board-object-highlight" :class (css :stroke (v :object-hover-rect))
          :stroke-width 1.5 :vector-effect :non-scaling-stroke :stroke-linecap :round :stroke-linejoin :round
          :pointer-events :none :d d}])

(defn- object-hover
  "Original: object-hover** (OMg)."
  [vk object]
  (when (<sub ::hover/hover-outline-visible? vk (:item-id object))
    (when-let [d (outline-path object)]
      [highlight object d])))

(defn- connectable? [object]
  (and (hover/not-group? object) (not= :connector (get-in object [:data :object-type]))))

(defn- connect-highlight
  "While drawing a connector or moving one's end: the object it would
  attach to. Original: IMg.
  TODO(port): the block of an object with blocks (fEd)."
  [vk]
  (when-let [object (<sub ::hover/top-hover-object vk connectable?)]
    (when-let [d (outline-path object)]
      ^{:key (str (:item-id object))} [highlight object d])))

(defn hover-layer
  "Original: RMg (its default, PMg)."
  [vk]
  (if (or (<sub :board.tool.state/active-connector?)
          (:connect-to-highlight? (<sub :board.tool.state/active-sec-tool)))
    [connect-highlight vk]
    (when-let [object (<sub ::hover/top-hover-object vk hover/not-group?)]
      ^{:key (str (:item-id object))} [object-hover vk object])))
