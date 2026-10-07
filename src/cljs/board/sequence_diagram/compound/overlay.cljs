(ns board.sequence-diagram.compound.overlay
  "What the board draws over a selected sequence diagram besides its own
  selection: the outline of the selected part and of the part under the
  pointer, the handles at the ends of the selected event (and of the event
  end the pointer is at), the participant an end being dragged would go to,
  and, as the pointer moves near the lifelines and between the participants,
  the places to add a part (board.sequence-diagram.compound.quickadd).
  Original: uLg for :sequence-diagram (OGh with NGh, MGh, QGh, UGh; main.js:
  333205-333355, 499641-499646)."
  (:require [board.compound.selection :as selection-state]
            [board.pointer.state.busy]
            [board.selection.views :as selection-views]
            [board.movable.views.selection :as sel]
            [board.sequence-diagram.compound :as compound]
            [board.sequence-diagram.compound.quickadd :as quickadd]
            [board.sequence-diagram.compound.drag :as drag]
            [board.sequence-diagram.diagram :as diagram]
            [board.sequence-diagram.drag :as model]
            [board.state.access]
            [board.viewport.state]
            [geom.rect :as rect]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private selection-color
  "The color of a part's outline. Original: NGh."
  "oklch(67% 0.184343 301)")

(defn- outline
  "The outline of a part (its rect, `r`), `opacity` faint when it isn't the
  one the pointer is on. Original: NGh."
  [r zoom opacity]
  [:rect (merge r {:fill :none :stroke selection-color :stroke-width (* zoom 1.5) :pointer-events :none
                   :stroke-linecap :round :stroke-linejoin :round :opacity opacity})])

(defn- same-part? [a b]
  (and a b (= (:sub-object-type a) (:sub-object-type b)) (= (:identifier a) (:identifier b))))

(defn- end-handle
  "The handle at end `which` of event `e`, which a press drags. Original: wNf in QGh."
  [vk object e which zoom]
  (let [{ox :x oy :y} (compound/object-rect object)
        {:keys [x y]} (model/end-point (diagram/positions object) e which)]
    ^{:key (str (:identifier e) which)}
    [sel/round-handle {:x (+ ox x) :y (+ oy y) :zoom zoom :data-wc "event-endpoint-handle" :cursor "ew-resize"
                       :on-mouse-down (fn [^js ev]
                                        (when (zero? (.-button ev))
                                          (.stopPropagation ev)
                                          (drag/press-end! vk object ev (:identifier e) which)))}]))

(defmethod selection-views/object-selection* :sequence-diagram [vk object]
  (let [id (:item-id object)
        sub (<sub ::selection-state/selected-sub-object id)
        zoom (<sub :board.viewport.state/zoom vk)
        pointer (<sub :board.viewport.state/pointer-pos vk)
        busy? (<sub :board.pointer.state.busy/pointer-busy?)
        writable? (<sub :board.state.access/readwrite? vk)
        dragging (<sub ::drag/drag-state id)
        inside? (and pointer (not busy?) (rect/contains-point? (compound/object-rect object) pointer))
        hover (when inside? (compound/sub-object-at object pointer))
        other-hover (when (and hover (not (same-part? hover sub))) hover)
        positions (diagram/positions object)
        origin (compound/object-rect object)
        rel (when pointer {:x (- (:x pointer) (:x origin)) :y (- (:y pointer) (:y origin))})
        events (diagram/events object)
        part-r (fn [p] (compound/part-rect object (:identifier p)))
        selected-event (when (= :event (:sub-object-type sub)) (diagram/event object (:identifier sub)))
        hover-end (when (and writable? inside? (not dragging))
                    (let [h (model/event-at-end positions events rel)]
                      (when (and h (not= (:event-id h) (:identifier sub))) h)))]
    [:g
     ;; The diagram's own selection fades while a part is selected and the
     ;; pointer is away from it or on a part.
     [:g {:opacity (if (and sub (or (not inside?) (some? hover))) 0.3 1)}
      ((get-method selection-views/object-selection* :default) vk object)]
     (when-let [r (some-> sub part-r)]
       (outline r zoom (if (and inside? other-hover) 0.3 1)))
     (when-let [r (some-> other-hover part-r)]
       (outline r zoom 1))
     ;; The ends of the selected event.
     (when (and writable? selected-event (not busy?) (not dragging))
       [:g
        (end-handle vk object selected-event :from zoom)
        (end-handle vk object selected-event :to zoom)])
     ;; An end of another event that the pointer is at.
     (when-let [{:keys [event-id which]} hover-end]
       (end-handle vk object (diagram/event object event-id) which zoom))
     ;; The participant an end being dragged would go to. Original: MGh.
     (when (= :end (:type dragging))
       (when-let [r (some-> (:target dragging) (as-> t (compound/part-rect object t)))]
         [:rect (merge r {:fill :none :stroke selection-color :stroke-width (* zoom 3) :pointer-events :none
                          :stroke-linecap :round :stroke-linejoin :round :rx 8 :ry 8 :opacity 0.7})]))
     ;; The places to add a participant or an event. Original: LGh.
     [quickadd/hover-layer vk object]]))
