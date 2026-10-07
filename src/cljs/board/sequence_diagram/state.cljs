(ns board.sequence-diagram.state
  "Sequence diagram actors on the board: the tool that places one, its
  lifeline's handle, how connectors lock to the lifeline, and the actor in
  the pointer, resize and editor machinery. Original:
  board.sequence-diagram.state (K7e, P7e, Z7e; main.js:285877-286023,
  479359-479452) and the :sd-actor methods of the type namespaces.
  A selected actor shows the quick-add pill at its lifeline while the pointer
  is on it (board.sequence-diagram.quickadd: T7e, U7e, V7e, X7e: a click
  adds a connector to the nearest actor at that height, a drag draws one);
  connectors are drawn from an actor with the connector tool and lock to its
  lifeline where they meet it (cEd)."
  (:require [board.canvas.pointer.handle :as handle]
            [board.connector.state.add :as connector-add]
            [board.editor.views :as editor-views]
            [board.guides.model :as guides]
            [board.grid.state]
            [board.guides.state :as guides-state]
            [board.guides.state.toggle]
            [board.hover.state :as hover]
            [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.movable.views.selection :as sel]
            [board.object.state.upd :as upd]
            [board.resize.state :as resize]
            [board.sequence-diagram.actor]
            [board.sequence-diagram.compound.combine]
            [board.sequence-diagram.compound.overlay]
            [board.sequence-diagram.compound.state]
            [board.sequence-diagram.compound.tool]
            [board.sequence-diagram.model :as model]
            [board.sequence-diagram.quickadd :as quickadd]
            [board.tool.state :as tool]
            [board.tool.views :as tool-views]
            [board.undo.state :as undo]
            [board.viewport.state]
            [items.state :as items]
            [geom.rect :as rect]
            [uni.flow :as flow :refer [<sub]]))

;; ---------------------------------------------------------------------------
;; The tool

(defmethod tool/pri-tool :sd-actor-add [k]
  {:key k :type :sd-actor :icon :obj-actor-20 :tooltip "Sequence diagram actor" :cursor add/crosshair-cursor
   :no-object-select? true})

(defmethod add/new-object-data :sd-actor [_ _]
  ;; Original: N_f.
  {:object-type :sd-actor
   :style {:deco :outline :color :whimsy-blue}
   :rect {:width model/default-width :height 48}
   :stem-height model/default-stem-height
   :content (add/template-block :sd-actor)
   :v 91
   :hitboxes nil
   :ref-item-deps nil})

;; An actor is placed with a click and opens for its name; it can be widened
;; as it is dragged out, and is as tall as its name.
(defmethod add-views/edit-on-add? :sd-actor [_] true)
(defmethod add-views/resizable-height? :sd-actor [_] false)
(defmethod add-views/min-size :sd-actor [object] {:width (model/min-width object) :height 24})

(defmethod tool-views/tool-mouse-move :sd-actor [db _ vk info] (add-views/update-placeholder-pos db vk info))
(defmethod tool-views/tool-mouse-leave :sd-actor [db _ _ _] (add-views/preadd-leave-canvas db))
(defmethod tool-views/tool-mouse-down :sd-actor [_ vk e] (add-views/start-placement! vk e))

;; ---------------------------------------------------------------------------
;; Hit testing, sizes and the editor

(defmethod hover/hit-object? :sd-actor [_ object pos] (model/hit? object pos))

(defmethod resize/min-size :sd-actor [object] {:width (model/min-width object) :height 24})

(defn- connector-dys [db actor]
  (model/connection-dys (get-in db [:items (:parent-id actor) :woc :items]) (:item-id actor)))

(defn- scaled-stem-end-y
  "Where the lifeline's end is once the selection `sel-rect` became
  `new-sel-rect`. Original: b7b of p6e."
  [initial sel-rect new-sel-rect]
  (let [{:keys [y]} (model/stem-end initial)
        sy (if (pos? (:height sel-rect)) (/ (:height new-sel-rect) (:height sel-rect)) 1)]
    (+ (:y new-sel-rect) (* sy (- y (:y sel-rect))))))

(defmethod resize/adjust-resized :sd-actor [db resized initial {:keys [objects sel-rect new-sel-rect]}]
  ;; The lifeline never gets shorter than its connectors need; resized with
  ;; others it scales with the selection. Original: W9e.
  (let [min-h (model/min-stem-height resized (connector-dys db resized))
        top (get-in resized [:data :rect :y])]
    (model/with-stem-height
      resized
      (if (> (count objects) 1)
        (max (- (scaled-stem-end-y initial sel-rect new-sel-rect) top) min-h)
        (max (model/stem-height resized) min-h)))))

(defmethod editor-views/text-style :sd-actor [object]
  {:font-size (model/font-px object) :align :center
   :padding {:top (:top model/padding) :right (:right model/padding) :bottom (:bottom model/padding)
             :left (:left model/padding)}})

;; ---------------------------------------------------------------------------
;; Connectors lock to the lifeline

(defmethod connector-add/object-rel :sd-actor [pos object]
  ;; An end on the lifeline is locked to it: its height below the actor's top
  ;; is kept (:dy), and it meets the lifeline's center. Original: cEd.
  (let [rel (connector-add/abs->rel pos (model/rect-of object))
        stem (model/hit-rect object)]
    (if (and (> (:y pos) (rect/top stem)) (<= (:y pos) (rect/bottom stem)))
      (assoc (dissoc rel :ry) :rx 0.5 :dy (- (:y pos) (:y (model/rect-of object))) :a :x :locked? true)
      (dissoc rel :dy :locked?))))

;; ---------------------------------------------------------------------------
;; The lifeline's handle. Original: rHh, qHh and Z7e.

(defn- lifeline-to
  "The lifeline of actor `id` as long as to reach board point `pos` (snapped
  to the grid unless snapping is off), but no shorter than its connectors
  need. Original: Z7e."
  [db vk id pos]
  (let [object (items/get-item db id)
        snap? (not (flow/sub db :board.guides.state.toggle/no-snap?))
        y (if snap?
            (guides/snap-coordinate :y (:y pos) (flow/sub db ::guides-state/snap-distance vk) nil nil
                                    (flow/sub db :board.grid.state/grid-size vk))
            (:y pos))
        height (max (- y (get-in object [:data :rect :y])) (model/min-stem-height object (connector-dys db object)))]
    (upd/update-object db (model/with-stem-height object height))))

(defmethod sel/quickadd* :sd-actor [object vk] [quickadd/side-buttons object vk])

(defmethod sel/extra-handles :sd-actor [object vk]
  (let [zoom (<sub :board.viewport.state/zoom vk)
        {:keys [x y]} (model/stem-end object)
        id (:item-id object)]
    ;; (The pill that adds a connector to the nearest actor is at the lifeline.)
    [:g
     [quickadd/pill vk object]
     [sel/round-handle {:x x :y y :zoom zoom :data-wc "lifeline-length-handle" :cursor "ns-resize"
                        :on-mouse-down (fn [^js e]
                                         (when (zero? (.-button e))
                                           (.stopPropagation e)
                                           (handle/start! vk e {:start [(fn [db] db)]
                                                                :move (fn [^js ev]
                                                                        [lifeline-to vk id
                                                                         (flow/sub @flow/app-db :board.viewport.state/window->board-pos vk
                                                                                   {:x (.-pageX ev) :y (.-pageY ev)})])
                                                                :finish [(fn [db] (undo/reg-checkpoint db :operation :undo/move-anchor))]
                                                                :cancel [(fn [db] db)]})))}]]))
