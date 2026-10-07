(ns board.sequence-diagram.compound.drag
  "Dragging the parts of a sequence diagram with the pointer: a participant
  to another place among the participants, an event to another place among
  the events (and, sideways, to other participants), and the end of an event
  to another participant. A press on a part of the selected diagram selects
  it and, once the pointer has moved a little, drags it; released without
  having moved, a press on the selected part edits it. With Alt held as it
  starts, a copy of the part is dragged. While it is dragged the diagram is
  drawn as it will be once the part is dropped, the part at the pointer
  (the object's :drag, see board.sequence-diagram.compound/build).
  Original: board.sequence-diagram.compound (pCh, xCh, yCh, zCh, ACh, BCh,
  Zdn the drag of a part, eFh the drag of an event's end, vDh, cFh and lDh
  where it is dropped; main.js:331172-331260, 332530-332556, 499346-499480)."
  (:require [board.canvas.pointer.handle :as handle]
            [board.compound.selection :as selection-state :refer [select-sub-object selected-sub-object]]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.sequence-diagram.compound :as compound]
            [board.sequence-diagram.diagram :as diagram]
            [board.sequence-diagram.drag :as model]
            [board.undo.state :as undo]
            [board.viewport.state]
            [items.state :as items]
            [uni.flow :as flow]))

;; The drag in progress, by diagram id: {:type :participant|:event|:end, :id (the
;; part), :start (the board point it began at), :positions, :participants and
;; :events (the diagram as it was), :dragged? (the pointer has moved past the
;; threshold), :index, :ends (where it would be dropped), :copy? (a copy of the
;; part is being dragged)}. Original: board.sequence-diagram.compound's
;; rBi state (sBi, CBi).
(defn drag-state [db id] (get-in db [::drag id]))

(flow/reg-sub ::drag-state (fn [db id] (get-in db [::drag id])))

(defn- clear-drag [db id] (update db ::drag dissoc id))

(defn- snapshot
  "The diagram as the drag will measure it: where its parts were."
  [object]
  {:positions (diagram/positions object)
   :participants (diagram/participants object)
   :events (diagram/events object)
   :origin (compound/object-rect object)})

(defn- relative [{:keys [origin]} pos] {:x (- (:x pos) (:x origin)) :y (- (:y pos) (:y origin))})

(defn- put-preview
  "`object` of the drag in `st` drawn as it will be dropped, saved without the
  drag it shows."
  [db id st pos]
  (let [object (items/get-item db id)
        d {:type (:type st) :id (:id st) :index (:index st) :ends (:ends st) :pointer pos :start (:start st)}
        shown (-> (assoc-in object [:data :drag] d)
                  (render/render-object (placeholder/render-context db (:parent-id object)))
                  (update :data dissoc :drag))]
    (upd/update-object db shown)))

(defn- target
  "Where a part dragged to board point `pos` is dropped: its :index among its
  kind and, for an event, its :ends. Original: Zdn's T4 (XEh, YEh, aFh)."
  [{:keys [type id participants events positions] :as st} pos]
  (let [rel (relative st pos)]
    (case type
      :participant {:index (model/participant-index (:x rel) participants positions)}
      :event (let [e (some #(when (= id (:identifier %)) %) events)]
               {:index (model/event-index (:y rel) events positions)
                :ends (model/event-ends (:x rel) participants positions e)})
      ;; An end goes to the participant nearest the pointer. Original: eFh's dFh.
      :end (let [e (some #(when (= id (:identifier %)) %) events)
                 participant (model/nearest-participant (:x rel) participants positions)]
             {:target participant
              :ends (when e (assoc (select-keys e [:from :to]) (:which st) participant))}))))

(defn- duplicate
  "A copy of the dragged part, which the drag goes on with. Original: ZAi,
  W6e and X6e."
  [db id {:keys [type] part-id :id :as st}]
  (let [new-id (random-uuid)
        object (items/get-item db id)
        copied (case type
                 :participant (diagram/duplicate-participant object part-id new-id)
                 :event (let [e (diagram/event object part-id)]
                          (diagram/duplicate-event object part-id new-id (:from e) (:to e))))
        rendered (render/render-object copied (placeholder/render-context db (:parent-id object)))
        db (upd/update-object db rendered)]
    (assoc-in db [::drag id] (merge st (snapshot rendered) {:id new-id :copy? true}))))

(defn drag-to
  "The drag of a part of diagram `id` goes on to board point `pos`; the first
  move (`first?`), with Alt held, makes a copy of the part first."
  [db id pos {:keys [first? alt?]}]
  (let [db (if (and first? alt?) (duplicate db id (drag-state db id)) db)
        st (merge (drag-state db id) {:dragged? true})
        st (merge st (target st pos))
        db (assoc-in db [::drag id] st)]
    (put-preview db id st pos)))

(defn- checkpoint [db operation] (undo/reg-checkpoint db :operation operation))

(defn finish
  "The part is dropped where it is: the diagram has it there, the part is
  selected, and an undo step is made; a press that moved nothing leaves
  everything as it was. Original: Zdn's VAi (vDh, cFh)."
  [db id]
  (let [{:keys [dragged? type] part-id :id :as st} (drag-state db id)
        db (clear-drag db id)]
    (if-not dragged?
      db
      (let [object (items/get-item db id)
            dropped (render/render-object (model/after-drag object st) (placeholder/render-context db (:parent-id object)))
            db (upd/update-object db dropped)
            db (case type
                 :participant (select-sub-object db id {:sub-object-type :participant :identifier part-id})
                 ;; (An event keeps which end is left, for the keys.)
                 :event (select-sub-object db id {:sub-object-type :event :identifier part-id
                                                  :endpoint-keys (diagram/ends-order dropped (diagram/event dropped part-id))})
                 db)]
        (if (and (= :end type)
                 (= (:target st) (get (some #(when (= part-id (:identifier %)) %) (:events st)) (:which st))))
          db ; (Let go on the end's own participant: nothing changed.)
          (checkpoint db (case type
                           :participant (if (:copy? st) :undo/duplicate-participant :undo/reorder-participant)
                           :event (if (:copy? st) :undo/duplicate-event :undo/reorder-event)
                           :end :undo/set-event-endpoint)))))))

(flow/reg-event ::drag-to drag-to)
(flow/reg-event ::finish finish)

(defn- begin
  "Remembers the diagram as the drag of `part` starts (`which`: of an event's
  end)."
  [db id part pos & [which]]
  (let [object (items/get-item db id)]
    (assoc-in db [::drag id] (merge {:type (if which :end (:sub-object-type part)) :id (:identifier part) :which which :start pos}
                                    (snapshot object)))))

(defn press!
  "A press `e` at board point `pos` on `part` of diagram `object`: the part is
  selected and dragged by the pointer, or, when the pointer didn't move,
  edited if it was selected already. Returns whether the pointer was taken. `select-part` and `edit` select the part
  and open it for editing.
  Original: oFh and Zdn."
  [vk object ^js e part pos {:keys [select-part edit]}]
  (let [id (:item-id object)
        selected (selected-sub-object @flow/app-db id)
        edit-on-click? (and selected (= (select-keys selected [:sub-object-type :identifier]) part))
        dragging? (atom false)
        window->board (fn [^js ev] (flow/sub @flow/app-db :board.viewport.state/window->board-pos vk {:x (.-pageX ev) :y (.-pageY ev)}))]
    (when-not (= selected part) (select-part))
    (boolean
     (handle/start! vk e {:start [begin id part pos]
                          :move (fn [^js ev]
                                  (let [p (window->board ev)]
                                    (when (or @dragging? (>= (js/Math.hypot (- (:x p) (:x pos)) (- (:y p) (:y pos))) model/move-threshold))
                                      (let [first? (not @dragging?)]
                                        (reset! dragging? true)
                                        [drag-to id p {:first? first? :alt? (.-altKey ev)}]))))
                          :finish [finish id]
                          :cancel [(fn [db] (clear-drag db id))]
                          :after-finish (fn [_]
                                          ;; Pressed and let go where it was: on the part that was selected, edit it.
                                          (when (and (not @dragging?) edit-on-click?) (edit)))}))))

(defn press-end!
  "A press `e` on the handle at end `which` (:from or :to) of event `event-id`
  of diagram `object`: the end is dragged to the participant nearest the
  pointer, where it is dropped. Original: eFh (and the handles of QGh, UGh)."
  [vk object ^js e event-id which]
  (let [id (:item-id object)
        part {:sub-object-type :event :identifier event-id}
        window->board (fn [^js ev] (flow/sub @flow/app-db :board.viewport.state/window->board-pos vk {:x (.-pageX ev) :y (.-pageY ev)}))
        start (window->board e)
        dragging? (atom false)]
    (boolean
     (handle/start! vk e {:start [begin id part start which]
                          :move (fn [^js ev]
                                  (let [p (window->board ev)]
                                    (when (or @dragging? (>= (js/Math.hypot (- (:x p) (:x start)) (- (:y p) (:y start))) model/move-threshold))
                                      (reset! dragging? true)
                                      [drag-to id p {}])))
                          :finish [finish id]
                          :cancel [(fn [db] (clear-drag db id))]}))))
