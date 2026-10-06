(ns board.plan.stack.canvas
  "A stack on the canvas: its plus button is drawn on it, the hand shows over
  it, and pressing it adds a card. Original: the :stack methods of dRf,
  j$g, $9g and eeh (main.js:498589-498630) with WAh (main.js:330437).
  TODO(port): the plus button's hover look (jAi) and the \"N more\" button."
  (:require [board.canvas.draw :as draw]
            [board.canvas.events :as events]
            [board.plan.stack.object :as object]
            [board.plan.stack.state :as state]
            [board.state.access]
            [geom.rect :as rect]
            [red.canvas.draw :as canvas-draw]
            [uni.flow :as flow]))

(defn- on-add-button? [object pos]
  (rect/contains-point? (object/add-button-rect object) pos))

(defmethod draw/draw-object :stack [ctx object rect deps flags scale on-load]
  (let [drawn ((get-method draw/draw-object :default) ctx object rect deps flags scale on-load)]
    (when drawn
      (let [{:keys [cx cy r]} (object/add-button-circle object)]
        (canvas-draw/draw! ctx
                           [:g
                            [:circle {:cx cx :cy cy :r r :fill "#FFFFFF" :data-fill "stack-bg/white"
                                      :stroke "#293744" :data-stroke "stack-text/default" :stroke-opacity 0.1 :stroke-width 1
                                      :shadow {:x 0 :y 2 :blur 6 :opacity 0.05}}]
                            [:path {:d (str "M" (- cx 6) " " cy "L" (+ cx 6) " " cy "M" cx " " (- cy 6) "L" cx " " (+ cy 6))
                                    :fill "none" :stroke "#293744" :data-stroke "stack-icon/default" :stroke-width 2
                                    :stroke-linecap :round}]]
                           :color-mapping (:color-mapping flags))
        ctx))))

(defmethod draw/cursor :stack [_vk object pos]
  (when (on-add-button? object pos) :pointer))

(defmethod events/clickable-in-pan-mode? :stack [_vk object pos]
  (on-add-button? object pos))

(defmethod events/on-mouse-down :stack [vk object ^js e pos]
  (if (and (zero? (.-button e)) (on-add-button? object pos)
           (flow/sub @flow/app-db :board.state.access/readwrite? vk))
    (do (flow/dispatch ::state/add-button-clicked vk (:item-id object))
        (.stopPropagation e)
        (.preventDefault e))
    ((get-method events/on-mouse-down :default) vk object e pos)))
