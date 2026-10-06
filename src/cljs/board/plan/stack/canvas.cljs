(ns board.plan.stack.canvas
  "A stack on the canvas: its plus button is drawn on it, the hand shows over
  it, and pressing it adds a card. Original: the :stack methods of dRf,
  j$g, $9g and eeh (main.js:498589-498630) with WAh and QAh (main.js:330394,
  330437). The plus and bottom buttons draw darker under the pointer (jAi, hAi)."
  (:require [board.canvas.draw :as draw]
            [board.canvas.events :as events]
            [board.plan.stack.object :as object]
            [board.plan.stack.state :as state]
            [board.plan.stack.panel-state]
            [board.state.access]
            [board.text.layout :as layout]
            [theme.model.token :as token]
            [theme.state]
            [geom.rect :as rect]
            [red.canvas.draw :as canvas-draw]
            [uni.flow :as flow]))

(defn- panel-open? [object]
  (= (:item-id object) (flow/sub @flow/app-db :board.plan.stack.panel-state/open-stack-id)))

(defn- close-button-rect
  "The Close button a stack shows while its panel is open."
  [object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])]
    {:x (+ x 12) :y (+ y height -48) :width (- width 24) :height 36}))

(defn- on-close-button? [object pos]
  (and (panel-open? object) (rect/contains-point? (close-button-rect object) pos)))

(defn- on-add-button? [object pos]
  (and (not (panel-open? object)) (rect/contains-point? (object/add-button-rect object) pos)))

(def ^:private sidebar-icon
  "The icon on the bottom button: a panel with its right side cut out. Original: QAh."
  "M0.3 0.3C0.1 0.5 0 0.7 0 1V13C0 13.2 0.1 13.5 0.2 13.6C0.4 13.9 0.7 14 1 14H17C17.6 14 18 13.6 18 13V1C18 0.4 17.6 0 17 0H1C0.7 0 0.4 0.1 0.3 0.3ZM16 2H12V12H16V2Z")

(defn- bottom-button
  "The button along the bottom of a stack: its \"N more\" or, with the panel
  open, Close. A white box (its border and shadow darker under the pointer)
  with the label, shifted right to leave room for the sidebar icon.
  Original: QAh."
  [object label hover? theme]
  (let [{:keys [x y width height]} (object/more-button-rect object)
        tw (layout/measure label 18)
        tx (+ x (/ width 2) (- (/ tw 2)) 14)
        text-col (token/token->csscol :stack-text :default theme :light)
        icon-col (token/token->csscol :stack-icon :default theme :light)]
    [:g
     [:rect {:x x :y y :width width :height height :rx 2 :ry 2 :fill "#FFFFFF" :data-fill "stack-bg/white"
             :stroke text-col :data-stroke "stack-text/default" :stroke-opacity (if hover? 0.2 0.1) :stroke-width 1
             :shadow {:x 0 :y 2 :blur 6 :opacity (if hover? 0.08 0.03)}}]
     [:text {:x tx :y (+ y 24) :font-size 18
             :font-family "Dinsical, system-ui, sans-serif" :fill text-col :data-fill "stack-text/default"} label]
     [:g {:transform (str "translate(" (js/Math.floor (- tx 28)) " " (js/Math.floor (- (+ y (/ height 2)) 7)) ")")}
      [:path {:d sidebar-icon :fill icon-col :data-fill "stack-icon/default" :fill-rule :evenodd}]]]))

(defmethod draw/draw-object :stack [ctx object rect deps flags scale on-load]
  (let [drawn ((get-method draw/draw-object :default) ctx object rect deps flags scale on-load)]
    (when drawn
      (let [db @flow/app-db
            theme (flow/sub db :theme.state/theme (:file-id (:viewport-key deps)))
            pointer (:stack-pointer deps)
            hover-add? (and pointer (rect/contains-point? (object/add-button-rect object) pointer))
            hover-bottom? (and pointer (rect/contains-point? (object/more-button-rect object) pointer))]
        (if (:stack-panel-open? deps)
          (canvas-draw/draw! ctx
                             [:g
                              ;; The title hides while the panel shows it.
                              (let [{rx :x ry :y rw :width} (get-in object [:data :rect])]
                                [:rect {:x (+ rx 6) :y (+ ry 12) :width (- rw 12) :height 36 :fill "#FFFFFF" :data-fill "stack-bg/white"}])
                              (bottom-button object "Close" hover-bottom? theme)]
                             :color-mapping (:color-mapping flags))
          (let [{:keys [cx cy r]} (object/add-button-circle object)
                slot (when-let [i (:stack-slot deps)] (object/card-rect object i))
                color (get-in object [:data :style :color] :default)]
            (canvas-draw/draw! ctx
                               [:g
                                ;; A card dragged over the stack: its slot. Original: UAh.
                                (when slot
                                  [:rect (assoc slot :rx 3 :ry 3 :data-fill (token/token-str :stack-card-placeholder color)
                                                :fill (token/token->csscol :stack-card-placeholder color theme :light))])
                                [:circle {:cx cx :cy cy :r r :fill "#FFFFFF" :data-fill "stack-bg/white"
                                          :stroke "#293744" :data-stroke "stack-text/default" :stroke-opacity (if hover-add? 0.2 0.1) :stroke-width 1
                                          :shadow {:x 0 :y 2 :blur 6 :opacity (if hover-add? 0.1 0.05)}}]
                                [:path {:d (str "M" (- cx 6) " " cy "L" (+ cx 6) " " cy "M" cx " " (- cy 6) "L" cx " " (+ cy 6))
                                        :fill "none" :stroke "#293744" :data-stroke "stack-icon/default" :stroke-width 2
                                        :stroke-linecap :round}]
                                (when-let [n (get-in object [:data :more-count])]
                                  (bottom-button object (str n " more") hover-bottom? theme))]
                               :color-mapping (:color-mapping flags))))
        ctx))))

(defn- on-more-button? [object pos]
  (and (not (panel-open? object)) (get-in object [:data :more-count]) (rect/contains-point? (object/more-button-rect object) pos)))

(defmethod draw/cursor :stack [_vk object pos]
  (when (or (on-add-button? object pos) (on-more-button? object pos) (on-close-button? object pos)) :pointer))

(defmethod events/clickable-in-pan-mode? :stack [_vk object pos]
  (or (on-add-button? object pos) (on-more-button? object pos) (on-close-button? object pos)))

(defmethod events/on-mouse-down :stack [vk object ^js e pos]
  (cond
    (and (zero? (.-button e)) (on-close-button? object pos))
    (do (flow/dispatch :board.plan.stack.panel-state/close-panel)
        (.stopPropagation e)
        (.preventDefault e))
    (and (zero? (.-button e)) (on-more-button? object pos))
    (do (flow/dispatch :board.plan.stack.panel-state/open-panel (:item-id object))
        (.stopPropagation e)
        (.preventDefault e))
    (and (zero? (.-button e)) (on-add-button? object pos)
         (flow/sub @flow/app-db :board.state.access/readwrite? vk))
    (do (flow/dispatch ::state/add-button-clicked vk (:item-id object))
        (.stopPropagation e)
        (.preventDefault e))
    :else
    ((get-method events/on-mouse-down :default) vk object e pos)))
