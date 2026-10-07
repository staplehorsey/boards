(ns board.debug.views.overlay
  "The debug overlay: the highlighted things (a rect, a point or a path, in
  translucent red) and the drawings registered in board.debug.state/elements.
  Original: Iah, Hah, Eah and Gah (main.js:318153, 318112, 318043, 493384-493429),
  which swallow their own errors."
  (:require [board.debug.state :as state]
            [board.debug.state.search :as search]
            [board.viewport.state :as viewport]
            [geom.paper :as paper]
            [uni.flow :as flow :refer [<sub]]))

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

(defn- overlay [vk]
  [:g {:pointer-events :none}
   (for [[i [type data & opts]] (map-indexed vector (<sub ::state/highlighted-things))]
     ^{:key i} [:g (apply highlighted-thing type data vk opts)])
   (for [[id f] @state/elements]
     ^{:key (str id)} [:g (f vk)])
   ;; The chunks the AI search reads the board in. Original: Fah.
   (when (<sub ::search/chunk-highlighting-active?)
     (let [zoom (<sub ::viewport/zoom vk)]
       (for [[i r] (map-indexed vector (<sub ::search/highlighted-chunk-rects (:file-id vk)))]
         ^{:key (str "chunk-" i)} [:rect (assoc r :fill "rgba(255,0,0,0.1)" :stroke "red" :stroke-width (* zoom 2)
                                                :stroke-linecap "round" :stroke-linejoin "round")])))])

(defn debug-overlay
  "Original: Iah."
  [vk]
  (when (or (seq (<sub ::state/highlighted-things)) (seq @state/elements) (<sub ::search/chunk-highlighting-active?))
    [overlay vk]))
