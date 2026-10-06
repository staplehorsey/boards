(ns board.guides.views
  "Guide lines over the canvas while objects move, resize or are placed:
  alignment lines and equal-spacing marks; and the distances measured with
  alt held. Original: gbh, cbh, ebh, Xah, dbh, Wah, hbh, ibh
  (main.js:318203-318391).
  The original also sends a haptic tap (abh, bbh) in its desktop app."
  (:require [board.connector.state.move-anchor]
            [board.guides.state.alignment :as alignment]
            [board.guides.state.measure :as measure]
            [board.guides.state.spacing :as spacing]
            [board.guides.state.toggle]
            [board.object.state.moving]
            [board.hover.state]
            [board.movable.views.selection :as sel]
            [board.placeholder.state]
            [board.resize.state.info]
            [board.tool.state]
            [board.viewport.state]
            [board.wireframe.divider.endpoint]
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
                 (some? (<sub :board.wireframe.divider.endpoint/moving))
                 (<sub :board.resize.state.info/resizing? vk)
                 (some? (<sub :board.placeholder.state/visible-placeholder-object-in vk))
                 ;; The connector tool over an object: where a connector would start.
                 (= :connector (:type (<sub :board.tool.state/active-pri-tool))))
             (not (<sub :board.guides.state.toggle/hide-guides?))
             (not (<sub :board.guides.state.toggle/no-snap?)))
    (let [opts {:zoom (<sub :board.viewport.state/zoom vk) :color "var(--us-guide-92f150c0)"}]
      [:g {:pointer-events :none}
       [alignment-guides vk opts]
       [spacing-guides vk opts]])))

(def ^:private measure-color "oklch(60% 0.1775 16)")

(defn- measurement-guide
  "A distance: a line, a dashed line on to the measured object when it's off
  to the side, and a label with the length. Original: hbh."
  [vk {:keys [pos1 pos2 pos3 length]}]
  (let [zoom (<sub :board.viewport.state/zoom vk)
        c {:x (* (+ (:x pos1) (:x pos2)) 0.5) :y (* (+ (:y pos1) (:y pos2)) 0.5)}
        text (str (js/Math.round length))
        w (* (+ 10 (* 6 (count text))) zoom)
        h (* 18 zoom)]
    [:g
     [:line (line-attrs {:x1 (:x pos1) :y1 (:y pos1) :x2 (:x pos2) :y2 (:y pos2)} measure-color)]
     (when pos3
       [:line (assoc (line-attrs {:x1 (:x pos2) :y1 (:y pos2) :x2 (:x pos3) :y2 (:y pos3)} measure-color)
                     :stroke-dasharray 5)])
     [:rect {:x (- (:x c) (/ w 2)) :y (- (:y c) (/ h 2)) :width w :height h :fill measure-color :rx (* 3 zoom)}]
     [:text {:x (:x c) :y (+ (:y c) (* 4 zoom)) :fill "#FFFFFF" :font-size (* 12 zoom) :font-weight 500
             :text-anchor :middle}
      text]]))

(defn measurement-guides
  "The hovered object's outline and the distances to it. Original: ibh."
  [vk]
  (when (<sub ::measure/measuring? vk)
    [:g {:pointer-events :none}
     [sel/selection-rect* (<sub :board.hover.state/top-hover-object vk) vk]
     (map-indexed (fn [i g] ^{:key i} [measurement-guide vk g]) (<sub ::measure/guides vk))]))
