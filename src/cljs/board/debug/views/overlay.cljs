(ns board.debug.views.overlay
  "The debug overlay: the highlighted things (a rect, a point or a path, in
  translucent red), the highlighted AI-search chunks, and the snapping guides
  (every snap point of the objects around a move, which the sidebar's Viewport
  section turns on: blue lines for alignment, green marks for spacing; the ones
  by the pointer are thicker and show the rects they belong to).
  Original: Iah, Hah, Eah and Gah (main.js:318153, 318112, 318043, 493384-493429),
  which swallow their own errors, and the overlay snapping (QEm, main.js:496395)."
  (:require [board.debug.state :as state]
            [board.debug.state.search :as search]
            [board.guides.state.alignment :as alignment]
            [board.guides.state.spacing :as spacing]
            [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [geom.paper :as paper]
            [uni.flow :refer [<sub]]))

(defmulti highlighted-thing
  "How a highlighted thing of a type draws. Original: highlighted-thing* (Gah)."
  (fn [type _data _vk & _] type))

(defmethod highlighted-thing :default [type _ _ & _]
  (js/console.warn "board.debug.views.overlay/highlighted-thing not defined for type" type)
  nil)

(defmethod highlighted-thing :rect [_ {:keys [x y width height]} vk]
  (let [zoom (<sub ::viewport/zoom vk)
        flat? (or (zero? (or width 0)) (zero? (or height 0)))]
    [:rect (cond-> {:x x :y y :width width :height height :fill "rgba(255,0,0,0.1)"}
             flat? (assoc :width (+ (or width 0) zoom) :height (+ (or height 0) zoom)
                          :stroke-width (* 2 zoom) :stroke "oklch(60% 0.1775 16)"))]))

(defmethod highlighted-thing :pos [_ {:keys [x y]} vk]
  (let [zoom (<sub ::viewport/zoom vk)]
    [:g [:circle {:cx x :cy y :r (* zoom 16) :fill "rgba(255,0,0,0.1)"}]
     [:circle {:cx x :cy y :r zoom :fill "black"}]]))

(defmethod highlighted-thing :path [_ path vk & {:keys [show-points?]}]
  (let [zoom (<sub ::viewport/zoom vk)]
    [:g [:path {:d (paper/path-data path 3) :fill "none" :stroke "red" :stroke-width (* zoom 4)
                :stroke-linecap "round" :stroke-linejoin "round" :pointer-events "none"}]
     (when show-points?
       (for [[i seg] (map-indexed vector (paper/segments-of path))
             :let [[x y] (if (number? (first seg)) seg (first seg))]]
         ^{:key i} [:circle {:cx x :cy y :r (* zoom 3) :fill "red"}]))]))

(defn- snapping
  "The alignment lines and spacing marks of the snap points around a move. Original: QEm."
  [vk]
  (let [alignment? (<sub ::state/snapping-alignment?)
        spacing? (<sub ::state/snapping-spacing?)]
    (when (or alignment? spacing?)
      (let [view (<sub ::viewport/visible-canvas-rect vk)
            {px :x py :y} (<sub ::viewport/pointer-pos vk)
            zoom (<sub ::viewport/zoom vk)
            reach (* zoom 5)
            thick (* zoom 4)
            near? (fn [{:keys [x y]}]
                    (or (and px x (< (js/Math.abs (- px x)) reach))
                        (and py y (< (js/Math.abs (- py y)) reach))))
            vertical {:y1 (rect/top view) :y2 (rect/bottom view)}
            horizontal {:x1 (rect/left view) :x2 (rect/right view)}
            line (fn [{:keys [x y]} color width]
                   [:line (if x
                            (merge vertical {:x1 x :x2 x :stroke color :stroke-width width})
                            (merge horizontal {:y1 y :y2 y :stroke color :stroke-width width}))])]
        [:g
         (when spacing?
           (for [[i {:keys [snap-rect guide spacings] :as point}] (map-indexed vector (<sub ::spacing/active-snap-points vk))
                 :let [near (near? point) width (if near thick zoom)]]
             ^{:key (str "s" i)}
             [:g
              (when near
                (into [:g [:rect (merge snap-rect {:fill "rgba(0,255,0,0.1)"})]]
                      (for [r spacings]
                        [:rect (merge {:stroke-width width :stroke "oklch(83% 0.073284 184)" :width 1 :height 1} r)])))
              (line point "oklch(70% 0.1129 184)" width)]))
         (when alignment?
           (for [[i {:keys [rect] :as point}] (map-indexed vector (<sub ::alignment/active-snap-points vk))
                 :let [near (near? point)]]
             ^{:key (str "a" i)}
             [:g
              (when near [:rect (merge rect {:fill "rgba(0,0,255,0.1)"})])
              (line point "oklch(65% 0.136676 249)" (if near thick zoom))]))]))))

(defn- overlay [vk]
  [:g {:pointer-events :none}
   [snapping vk]
   (for [[i [type data & opts]] (map-indexed vector (<sub ::state/highlighted-things))]
     ^{:key i} [:g (apply highlighted-thing type data vk opts)])
   ;; The chunks the AI search reads the board in. Original: Fah.
   (when (<sub ::search/chunk-highlighting-active?)
     (let [zoom (<sub ::viewport/zoom vk)]
       (for [[i r] (map-indexed vector (<sub ::search/highlighted-chunk-rects (:file-id vk)))]
         ^{:key (str "chunk-" i)} [:rect (assoc r :fill "rgba(255,0,0,0.1)" :stroke "red" :stroke-width (* zoom 2)
                                                :stroke-linecap "round" :stroke-linejoin "round")])))])

(defn debug-overlay
  "Original: Iah."
  [vk]
  (when (or (seq (<sub ::state/highlighted-things)) (<sub ::search/chunk-highlighting-active?)
            (<sub ::state/snapping-alignment?) (<sub ::state/snapping-spacing?))
    [overlay vk]))
