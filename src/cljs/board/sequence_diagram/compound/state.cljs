(ns board.sequence-diagram.compound.state
  "Working on the parts of a sequence diagram: selecting a participant or an
  event, editing its text, adding, moving and removing them, and the keys
  and pointer that do so. Original: board.compound.selection (the selected
  sub-object), board.sequence-diagram.compound (cDh, rDh, gDh, tDh, CDh, DDh,
  FDh, JDh, KDh, WDh, XDh, YDh, ZDh, $Dh, aDh, jDh, pDh; main.js:331395-331830)
  and the :sequence-diagram methods of the editor and the canvas events
  (main.js:499494-499720).
  The text of a part is edited by the object's editor: while it is, the
  object's :content is that part's content and its :editing says which part
  (see `prepare-for-editing`; the original's editor works on the part's
  content directly, sO, LU, U5).
  Pointer drags of participants, events and event ends are in
  board.sequence-diagram.compound.drag, participant types in
  board.sequence-diagram.diagram, comments in
  board.sequence-diagram.compound.comment.state.
  TODO(port): the hover quick-add of a selected diagram (the \"+\" slots
  between and beside participants that add one, and the pills along a
  lifeline that add an event: original aGh/gGh/eGh and KGh/JGh/EGh/tGh) and
  the AI tools' view of a diagram (Tqg; the port has no AI tool framework).
  The same changes are made with the keys, the bar and the context menu of
  the selected part."
  (:require [board.canvas.events :as events]
            [board.compound.selection :as selection-state :refer [clear-selection select-sub-object selected-sub-object]]
            [board.contextbar.state.frame :as contextbar-frame]
            [board.editor.state :as editor]
            [board.editor.views :as editor-views]
            [board.input.state :as input]
            [board.object.render :as render]
            [board.object.state.del :as del]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.state :as selection]
            [board.selection.views :as selection-views]
            [board.sequence-diagram.compound :as compound]
            [board.sequence-diagram.compound.drag :as drag]
            [board.state.access]
            [board.sequence-diagram.diagram :as diagram]
            [board.sequence-diagram.drag :as drag-model]
            [board.sequence-diagram.model :as model]
            [board.undo.state :as undo]
            [board.viewport.state]
            [items.state :as items]
            [geom.rect :as rect]
            [uni.flow :as flow :refer [<sub]]))

;; ---------------------------------------------------------------------------
;; The selected part (board.compound.selection)

(defn- sub [type id] {:sub-object-type type :identifier id})

(defn select-event
  "Selects event `id` of diagram `diagram-id`, remembering which of its ends
  is the left one. Original: aDh."
  [db diagram-id id]
  (let [object (items/get-item db diagram-id)
        e (diagram/event object id)]
    (select-sub-object db diagram-id (cond-> (sub :event id) e (assoc :endpoint-keys (diagram/ends-order object e))))))

(defn- select-part [db diagram-id {:keys [sub-object-type identifier]}]
  (if (= :event sub-object-type)
    (select-event db diagram-id identifier)
    (select-sub-object db diagram-id (sub :participant identifier))))

;; ---------------------------------------------------------------------------
;; Changing the diagram

(defn update-diagram
  "Applies (f diagram-object & args) to object `id`, rendered, and saves it."
  [db id f & args]
  (if-let [object (items/get-item db id)]
    (upd/update-object db (render/render-object (apply f object args)
                                                (placeholder/render-context db (:parent-id object))))
    db))

(flow/reg-event ::update-diagram update-diagram)

(defn- checkpoint [db operation] (undo/reg-checkpoint db :operation operation))

(declare prepare-object)

(defn- start-editing
  "Opens the selected part of diagram `id` for editing, its text selected: the
  object is made ready first, so the editor has the text to select."
  [db vk id]
  (let [object (items/get-item db id)
        prepared (prepare-object db object (selected-sub-object db id))
        db (cond-> db (not= prepared object) (upd/update-object prepared))]
    (input/set-input-object-id db id vk :force? true :autoselect :all)))

(defn- neighbor
  "The item after the one at `index` of `items`, else the one before it
  (what is left to select once it is removed). Original: p5c."
  [items index]
  (or (nth items (inc index) nil) (nth items (dec index) nil)))

(defn add-participant
  "A new participant at `index` of diagram `id`, selected and (with `vk`)
  opened for its name. A first one added at the left keeps the others where
  they are. Original: gDh with eDh."
  [db vk id index & {:keys [edit?] :or {edit? true}}]
  (let [new-id (random-uuid)
        before (items/get-item db id)
        old-first (first (diagram/participants before))
        old-x (when old-first (get-in (diagram/positions before) [(:identifier old-first) :rect :x]))
        db (update-diagram db id
                           (fn [o]
                             (let [o (diagram/add-participant o new-id index)]
                               (if (and (zero? index) old-x)
                                 ;; Rendered once for where the old first one lands, then moved.
                                 (let [r (render/render-object o (placeholder/render-context db (:parent-id o)))
                                       moved (- (get-in (diagram/positions r) [(:identifier old-first) :rect :x]) old-x)]
                                   (update-in o [:data :rect :x] - moved))
                                 o))))
        db (select-sub-object db id (sub :participant new-id))
        db (cond-> db (and edit? vk) (start-editing vk id))]
    (checkpoint db :undo/add-participant)))

(flow/reg-event ::add-participant add-participant)

(defn add-participant-beside
  "A participant next to `participant-id`, to its `side` (:left or :right).
  Original: KDh."
  [db vk id participant-id side]
  (if-let [i (diagram/participant-index (items/get-item db id) participant-id)]
    (add-participant db vk id (case side :left i :right (inc i)))
    db))

(flow/reg-event ::add-participant-beside add-participant-beside)

(defn add-event
  "A new event from participant `from` to `to` at `index` of diagram `id`,
  selected and (with `vk`) opened for its text. Original: tDh."
  [db vk id from to index & {:keys [style edit?] :or {edit? true}}]
  (let [event-id (random-uuid)
        db (update-diagram db id (fn [o]
                                   (cond-> (diagram/add-event o event-id from to index)
                                     style (update-in [:data :diagram :events event-id :style] merge style))))
        db (select-event db id event-id)
        db (cond-> db (and edit? vk) (start-editing vk id))]
    (checkpoint db :undo/add-event)))

(flow/reg-event ::add-event add-event)

(defn- delete-diagram [db id]
  (let [object (items/get-item db id)]
    (-> (del/delete-objects db [object]) (checkpoint :undo/delete))))

(defn delete-part
  "Removes the participant or event `sub` of diagram `id`: its neighbor is
  selected, or none when it was the last; the diagram goes with its last
  participant. Original: cDh, rDh, VDh."
  [db id {:keys [sub-object-type identifier]}]
  (let [object (items/get-item db id)]
    (case sub-object-type
      :participant (let [ps (diagram/participants object)]
                     (if (= 1 (count ps))
                       (delete-diagram db id)
                       (let [next (neighbor ps (diagram/index-of ps identifier))]
                         (-> (update-diagram db id diagram/remove-participant identifier)
                             (select-sub-object id (sub :participant (:identifier next)))
                             (checkpoint :undo/delete-participant)))))
      :event (let [es (diagram/events object)
                   next (neighbor es (diagram/index-of es identifier))
                   db (update-diagram db id diagram/remove-event identifier)]
               (-> (if next (select-event db id (:identifier next)) (clear-selection db id))
                   (checkpoint :undo/delete-event)))
      db)))

(flow/reg-event ::delete-part delete-part)

(defn move-participant
  "Participant `participant-id` a step `dir` (:left or :right). Original: JDh."
  [db id participant-id dir]
  (if-let [i (diagram/participant-target-index (items/get-item db id) participant-id dir)]
    (-> (update-diagram db id diagram/move-participant participant-id i) (checkpoint :undo/reorder-participant))
    db))

(defn move-event
  "Event `event-id` a step `dir` (:up or :down). Original: CDh."
  [db id event-id dir]
  (if-let [i (diagram/event-target-index (items/get-item db id) event-id dir)]
    (-> (update-diagram db id diagram/move-event event-id i) (checkpoint :undo/reorder-event))
    db))

(defn slide-event
  "Both ends of event `event-id` a participant `dir` (:left or :right). Original: DDh."
  [db id event-id dir]
  (if-let [slid (diagram/slide-event (items/get-item db id) event-id dir)]
    (-> (update-diagram db id (constantly slid)) (checkpoint :undo/set-event-endpoints))
    db))

(defn shift-endpoint
  "The `which` (:left or :right) end of event `event-id` a participant `dir`.
  Original: FDh."
  [db id event-id which dir]
  (let [object (items/get-item db id)
        selected (selected-sub-object db id)
        ends (when (= event-id (:identifier selected)) (:endpoint-keys selected))
        db (cond-> db (not ends) (select-event id event-id))]
    (if-let [[k participant-id] (diagram/shifted-endpoint object event-id which dir ends)]
      (-> (update-diagram db id diagram/set-event-endpoint event-id k participant-id)
          (checkpoint :undo/set-event-endpoint))
      db)))

(defn toggle-dashed "Original: jDh." [db id event-id]
  (-> (update-diagram db id diagram/toggle-dashed event-id) (checkpoint :undo/set-event-style)))

(defn flip-event "Original: pDh." [db id event-id]
  (-> (update-diagram db id diagram/flip-event event-id) (checkpoint :undo/flip-event)))

(defn set-part-color
  "The color of participant or event `identifier`."
  [db id {:keys [sub-object-type identifier]} color]
  (-> (update-diagram db id (fn [o]
                              (if (= :participant sub-object-type)
                                (assoc-in o [:data :diagram :participants identifier :style :color] color)
                                (diagram/set-event-style o identifier :color color))))
      (checkpoint :undo/set-color)))

(defn set-participant-type
  "Participant `participant-id` of `type` (:participant, :actor, :database,
  :boundary, :control, :queue or :collections): its icon beside its name.
  Original: dGh's M6e."
  [db id participant-id type]
  (-> (update-diagram db id diagram/set-participant-type participant-id type)
      (checkpoint :undo/set-participant-type)))

(flow/reg-event ::set-participant-type set-participant-type)
(flow/reg-event ::move-participant move-participant)
(flow/reg-event ::shift-endpoint shift-endpoint)
(flow/reg-event ::toggle-dashed toggle-dashed)
(flow/reg-event ::flip-event flip-event)
(flow/reg-event ::set-part-color set-part-color)

;; ---------------------------------------------------------------------------
;; Keyboard: moving about, and editing. Original: WDh, XDh, YDh, ZDh, $Dh.

(defn navigate
  "Selects the part a step `dir` from the selected one. Original: WDh."
  [db id dir]
  (let [object (items/get-item db id)
        current (selected-sub-object db id)]
    (if-let [next (and current (diagram/next-sub-object object current dir))]
      (select-part db id next)
      db)))

(defn edit-selected
  "Opens the selected part for editing, or selects the first one (the
  original's Enter in kb-mode/sequence-diagram)."
  [db vk id]
  (if (selected-sub-object db id)
    (start-editing db vk id)
    (if-let [first-part (diagram/first-sub-object (items/get-item db id))]
      (select-sub-object db id first-part)
      db)))

(defn add-after-selected
  "An event after the selected one (between the same participants), or from
  the selected participant to the next, opened for its text. Original: XDh."
  [db vk id]
  (let [object (items/get-item db id)
        {:keys [sub-object-type identifier]} (selected-sub-object db id)]
    (or
     (case sub-object-type
      :event (when-let [e (diagram/event object identifier)]
               (add-event db vk id (:from e) (:to e) (inc (diagram/event-index object identifier)) :style (select-keys (:style e) [:color])))
      :participant (let [ps (diagram/participants object)
                         i (diagram/index-of ps identifier)]
                     (when (and i (pos? (count ps)))
                       (let [other (:identifier (nth ps (if (< i (dec (count ps))) (inc i) (max 0 (dec i)))))]
                         (add-event db vk id identifier other 0))))
      nil)
     db)))

(defn move-selected
  "The selected part a step `dir`: an event up, down or (both ends) sideways,
  a participant sideways. Original: YDh."
  [db id dir]
  (let [{:keys [sub-object-type identifier]} (selected-sub-object db id)]
    (or (case sub-object-type
          :event (if (#{:up :down} dir) (move-event db id identifier dir) (slide-event db id identifier dir))
          :participant (when (#{:left :right} dir) (move-participant db id identifier dir))
          nil)
        db)))

(flow/reg-event ::move-selected-part move-selected)
(flow/reg-event ::navigate navigate)
(flow/reg-event ::add-after-selected add-after-selected)

;; ---------------------------------------------------------------------------
;; Editing a part's text

(defn part-content [object {:keys [sub-object-type identifier]}]
  (:content (case sub-object-type
              :participant (diagram/participant object identifier)
              (diagram/event object identifier))))

(defn- render-now [object]
  (render/render-object object (placeholder/render-context @flow/app-db (:parent-id object))))

(defn- prepare-object
  "`object` ready for its editor to work on the content of `selected`: the
  part's content is the object's, and it says which part is edited."
  [db object selected]
  (let [content (when (and selected (not (get-in object [:data :editing]))) (part-content object selected))]
    (if content
      (-> object
          (assoc-in [:data :editing] (select-keys selected [:sub-object-type :identifier]))
          (assoc-in [:data :content] content)
          (as-> o (render/render-object o (placeholder/render-context db (:parent-id o)))))
      object)))

(defmethod editor/prepare-for-editing :sequence-diagram [object]
  ;; The editor works on the content of the selected part.
  (prepare-object @flow/app-db object (flow/sub @flow/app-db ::selection-state/selected-sub-object (:item-id object))))

(defmethod editor/on-finish-editing :sequence-diagram [object]
  (if (get-in object [:data :editing])
    (-> object (update :data dissoc :content :editing) render-now)
    object))

(defmethod editor-views/text-style :sequence-diagram [object]
  (let [{:keys [sub-object-type]} (get-in object [:data :editing])]
    (if (= :participant sub-object-type)
      {:font-size (model/font-px {:data {:style (get-in object [:data :diagram :participants (get-in object [:data :editing :identifier]) :style])}})
       :align :center
       :padding model/padding}
      {:font-size 18 :align :center :padding {:top 2 :right 4 :bottom 2 :left 4}})))

(defmethod editor-views/editor-rect :sequence-diagram [object]
  (let [{:keys [sub-object-type identifier]} (get-in object [:data :editing])]
    (or (case sub-object-type
          :participant (compound/part-rect object identifier)
          :event (when-let [{:keys [x y width height]} (compound/part-text-rect object identifier)]
                   {:x (- x 4) :y (- y 2) :width (+ width 8) :height (+ height 4)})
          nil)
        (get-in object [:data :rect]))))

;; ---------------------------------------------------------------------------
;; The pointer. Original: eeh, YOf, reh.

(defn- selected-sub [vk object]
  (when (flow/sub @flow/app-db :board.selection.state/selected-only-object-id? vk (:item-id object))
    (flow/sub @flow/app-db ::selection-state/selected-sub-object (:item-id object))))

;; The bar of a selected part sits above it. Original: F1d.
(defmethod contextbar-frame/contextbar-alignment-rect :sequence-diagram [object {:keys [selected-sub-object] :as ctx}]
  (or (when selected-sub-object (compound/part-rect object (:identifier selected-sub-object)))
      ((get-method contextbar-frame/contextbar-alignment-rect :default) object ctx)))

(defmethod events/on-mouse-down :sequence-diagram [vk object ^js e pos]
  ;; A press on a part of the selected diagram selects it and drags it (a click
  ;; then edits it if it was selected already); elsewhere it clears the part.
  ;; Original: eeh (oFh).
  (let [db @flow/app-db
        id (:item-id object)
        selected? (flow/sub db :board.selection.state/selected-only-object-id? vk id)
        part (when selected? (compound/sub-object-at object pos))
        writable? (and (zero? (.-button e)) (flow/sub db :board.state.access/readwrite? vk))
        ;; An end of an event, near where the pointer is. Original: RCh.
        end (when (and selected? writable?)
              (let [{ox :x oy :y} (compound/object-rect object)]
                (drag-model/event-at-end (diagram/positions object) (diagram/events object)
                                         {:x (- (:x pos) ox) :y (- (:y pos) oy)})))]
    (cond
      (and end (drag/press-end! vk object e (:event-id end) (:which end))) (.stopPropagation e)
      (and part writable?
           (drag/press! vk object e part pos {:select-part #(flow/dispatch-sync ::select-part id part)
                                               :edit #(flow/dispatch-sync ::edit-selected vk id)}))
      (.stopPropagation e)
      :else (do (events/default-mouse-down vk object e pos)
                (cond
                  part (flow/dispatch-sync ::select-part id part)
                  selected? (flow/dispatch-sync ::selection-state/clear-selection id))))))

(flow/reg-event ::select-part select-part)

(defmethod events/mouse-inside-text-rect? :sequence-diagram [vk object pos]
  ;; A click where the selected part is edits it. Original: YOf.
  (when-let [{:keys [identifier]} (selected-sub vk object)]
    (some-> (compound/part-rect object identifier) (rect/contains-point? pos))))

(defmethod events/on-double-click :sequence-diagram [vk object ^js e]
  ;; A double click on a part selects and edits it.
  (let [pos (flow/sub @flow/app-db :board.viewport.state/window->board-pos vk {:x (.-pageX e) :y (.-pageY e)})
        part (compound/sub-object-at object pos)]
    (.stopPropagation e)
    (if part
      (do (flow/dispatch ::selection/select-object vk object)
          (flow/dispatch-sync ::select-part (:item-id object) part)
          (flow/dispatch-sync ::edit-selected vk (:item-id object)))
      (flow/dispatch ::selection/select-object vk object :enter-group? true :direct? false))))

(flow/reg-event ::edit-selected edit-selected)
