(ns board.sequence-diagram.actor
  "A sequence diagram actor (a participant): a rounded box with its name and
  a lifeline (the stem) hanging from it, which connectors attach to at a
  fixed height (their :dy). Original: the :sd-actor methods of
  board.object.model, board.object.gfx, board.hover.state,
  board.resize.model and board.guides.model (main.js:266143-266160,
  268630-268770, 285980-286015, 470560-472135, 479359-479452).
  Actors are drawn by `render` (the box, the text, the lifeline), the
  activation boxes along the lifeline where connectors meet it by
  `draw-object` (they follow the connectors, which render themselves).
  An actor with an :icon-name (a participant of a type, see
  board.sequence-diagram.diagram/type-icons) has the icon beside its name,
  the two centered together in the box (G7e, C7e)."
  (:require [board.canvas.draw :as draw]
            [board.sequence-diagram.model :refer [activation-boxes connection-dys default-width font-px full-rect icon-gap icon-name
                                                  icon-size min-width padding rect-of stem-height stem-rect text-padding]]
            [board.editor.canvas]
            [items.state]
            [board.guides.model :as guides]
            [board.object.model :as object-model]
            [board.object.render :as render]
            [board.text.layout :as layout]
            [board.wireframe.element.kit :as kit]
            [geom.rect :as rect]
            [uni.flow :as flow :refer [<sub]]))

(defn activation-gfx
  "The activation boxes of `object` for connectors meeting it at `dys`.
  Original: y7e."
  [object dys]
  (let [{:keys [x y width height]} (rect-of object)
        cx (+ x (/ width 2))]
    (into [:g]
          (map (fn [{bx :x by :y bw :width bh :height}]
                 [:rect {:x (js/Math.round (+ cx bx)) :y (js/Math.round (+ y by)) :width bw :height bh :rx 1 :ry 1}]))
          (activation-boxes dys height (stem-height object)))))

;; ---------------------------------------------------------------------------
;; Rendering. Original: H7e/G7e (the text and stem), with the sizing of Xue.

(defn- color-of [object] (get-in object [:data :style :color] :whimsy-blue))
(defn- filled? [object] (= :fill (get-in object [:data :style :deco])))

(defmethod render/render-object :sd-actor [object {:keys [theme]}]
  (let [{:keys [x y]} (rect-of object)
        width (max (min-width object) (or (:width (rect-of object)) default-width))
        px (font-px object)
        {pad-left :left pad-right :right} (text-padding object)
        inner-w (- width pad-left pad-right)
        {:keys [laid-out height] :as text} (kit/laid-out-text object px inner-w)
        h (max 24 (+ height (:top padding) (:bottom padding)))
        box {:x x :y y :width width :height h}
        text-box {:x (+ x pad-left) :y (+ y (/ (- h height) 2)) :width inner-w :height height}
        color (color-of object)
        fill? (filled? object)
        [text-tok text-col] (kit/color-of theme (if fill? :text-auto :text-col) color)
        [stem-tok stem-col] (kit/color-of theme :sd-stem color)
        cx (js/Math.round (+ x (/ width 2)))
        stem-h (max (stem-height object) (+ 30 h))
        object (-> object
                   (assoc-in [:data :rect] box)
                   (assoc-in [:data :stem-height] stem-h))
        line-x (fn [{:keys [width indent] :or {indent 0}}]
                 (+ x pad-left (/ (- inner-w width indent) 2)))
        ;; The icon and the name, centered together in the box: the icon on
        ;; the first line's height, then the space, then the name. Original: G7e.
        icon (when-let [match (some-> (icon-name object) (render/match-icon (icon-size object) :fill))]
               (let [size (icon-size object)
                     total (if (:empty? text) size (+ size (icon-gap object) (:width text)))
                     inner (- width (:left padding) (:right padding))]
                 (render/icon-gfx match {:x (+ x (:left padding) (/ (- inner total) 2))
                                         :y (+ y (:top padding) (/ (- (layout/line-height px) size) 2))
                                         :size size :id (:item-id object) :color [text-tok text-col]})))]
    (-> (kit/with-block-rects object laid-out box text-box)
        (assoc-in [:data :text-rect] text-box)
        (assoc-in [:data :gfx]
                  [:g
                   [:g
                    [:line {:x1 cx :y1 (+ y h) :x2 cx :y2 (dec (+ y stem-h)) :stroke-linecap :round :stroke-width 4
                            :data-stroke stem-tok :stroke stem-col}]
                    [:g.activation {:data-fill text-tok :fill text-col}]]
                   (if fill?
                     (let [[tok c] (kit/color-of theme :bg color)]
                       [:rect (assoc box :rx 8 :ry 8 :data-fill tok :fill c)])
                     (let [[stok sc] (kit/color-of theme :stroke-outline color)
                           [ftok fc] (kit/color-of theme :fill-outline color)]
                       [:rect.border (assoc box :rx 8 :ry 8 :stroke-width 2 :data-stroke stok :stroke sc
                                            :data-fill ftok :fill fc)]))
                   (render/text-gfx laid-out (:y text-box) px line-x [text-tok text-col])
                   icon]))))

;; ---------------------------------------------------------------------------
;; Per-type facts

(defmethod object-model/full-rect :sd-actor [object] (full-rect object))

(defmethod guides/object-snap-points :sd-actor [object]
  ;; Its box's lines, and the lifeline's center, which a connector snaps to.
  ;; Original: i3c.
  (let [r (rect-of object)
        stem (stem-rect object 0)]
    (when r
      (conj (vec (guides/rect-snap-points r)) {:x (+ (:x stem) (/ (:width stem) 2)) :rect stem}))))

;; ---------------------------------------------------------------------------
;; Drawing: the activation boxes follow the connectors

(defmethod draw/object-deps :sd-actor [vk object & _]
  {:hover-id (<sub :board.editor.canvas/object-hover-id vk (:item-id object))
   :connection-dys (connection-dys (<sub :items.state/parent-children (:file-id vk)) (:item-id object))})

(defn with-activation
  "`object` with the activation boxes for connectors meeting its lifeline at
  `dys` drawn into its gfx."
  [object dys]
  (if (seq dys)
    (update-in object [:data :gfx]
               (fn [[tag stem-g & more :as gfx]]
                 (if (vector? stem-g)
                   (into [tag (assoc stem-g 2 (let [[g attrs] (nth stem-g 2)]
                                                (into [g attrs] (rest (activation-gfx object dys)))))]
                         more)
                   gfx)))
    object))

(defmethod draw/draw-object :sd-actor [ctx object rect deps flags scale on-load]
  ((get-method draw/draw-object :default) ctx (with-activation object (:connection-dys deps)) rect deps flags scale on-load))
