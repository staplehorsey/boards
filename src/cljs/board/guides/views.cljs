(ns board.guides.views
  "Guide lines over the canvas while objects move, resize or are placed:
  alignment lines and equal-spacing marks. Original: gbh, cbh, ebh, Xah,
  dbh, Wah (main.js:318203-318347).
  The original also sends a haptic tap (abh, bbh) in its desktop app."
  (:require [board.connector.state.move-anchor]
            [board.guides.state.alignment :as alignment]
            [board.guides.state.spacing :as spacing]
            [board.guides.state.toggle]
            [board.object.state.moving]
            [board.placeholder.state]
            [board.resize.state.info]
            [board.viewport.state]
            [uni.flow :refer [<sub]]))

(defn- line-attrs
  "Original: Wah."
  [{:keys [x1 y1 x2 y2]} color]
  {:x1 x1 :y1 y1 :x2 x2 :y2 y2 :stroke-linecap :round :stroke color :stroke-width 0.5
   :vector-effect :non-scaling-stroke})

(defn- alignment-guide
  "Original: Xah."
  [{:keys [color]} {:keys [from to]}]
  [:line (line-attrs {:x1 (:x from) :y1 (:y from) :x2 (:x to) :y2 (:y to)} color)])

(defn- alignment-guides
  "Original: cbh."
  [vk opts]
  (when-let [guides (seq (<sub ::alignment/guides vk))]
    (into [:g] (map (fn [g] [alignment-guide opts g])) guides)))

(defn- spacing-guide
  "A gap: a line along it with a tick across each end. Original: dbh."
  [{:keys [zoom color]} {:keys [x y width height]}]
  (let [c (* zoom 4)]
    [:g
     [:line (line-attrs (if height {:x1 (- x c) :x2 (+ x c) :y1 y :y2 y} {:x1 x :x2 x :y1 (- y c) :y2 (+ y c)}) color)]
     [:line (line-attrs (if height
                          {:x1 (- x c) :x2 (+ x c) :y1 (+ y height) :y2 (+ y height)}
                          {:x1 (+ x width) :x2 (+ x width) :y1 (- y c) :y2 (+ y c)})
                        color)]
     [:line (line-attrs {:x1 x :y1 y :x2 (if width (+ x width) x) :y2 (if height (+ y height) y)} color)]]))

(defn- spacing-guides
  "Original: ebh."
  [vk opts]
  (when-let [guides (seq (<sub ::spacing/guides vk))]
    (into [:g] (map (fn [g] [spacing-guide opts g])) guides)))

(defn guides-layer
  "Original: gbh."
  [vk]
  (when (and (or (<sub :board.object.state.moving/moving-objects?)
                 (some? (<sub :board.connector.state.move-anchor/moving-anchor))
                 (<sub :board.resize.state.info/resizing? vk)
                 (some? (<sub :board.placeholder.state/visible-placeholder-object-in vk)))
             (not (<sub :board.guides.state.toggle/hide-guides?))
             (not (<sub :board.guides.state.toggle/no-snap?)))
    (let [opts {:zoom (<sub :board.viewport.state/zoom vk) :color "var(--us-guide-92f150c0)"}]
      [:g {:pointer-events :none}
       [alignment-guides vk opts]
       [spacing-guides vk opts]])))
