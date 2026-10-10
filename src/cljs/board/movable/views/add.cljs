(ns board.movable.views.add
  "Placing new objects: the placeholder follows the pointer; a press starts
  the placement, dragging sizes it, and the release adds it, selects it and
  starts editing its text. Original: board.movable.views.add (x3, w3, J1f,
  I1f; main.js:263615-263680, 469801-469816)."
  (:require [board.canvas.state]
            [board.flowchart.tools.state]
            [board.input.state :as input]
            [board.movable.state.add :as add]
            [board.placeholder.state :as placeholder]
            [board.resize.state :as resize]
            [board.selection.state :as selection]
            [board.tool.state :as tool]
            [board.tool.views :as tool-views]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [uni.flow :as flow]))

(defonce ^{:private true :doc "Whether a placement press is in progress."} pressed? (atom false))

(defn update-placeholder-pos
  "Original: w3."
  [db vk {:keys [page-xy target]}]
  (if @pressed?
    db
    (let [pos (flow/sub db ::viewport/window->board-pos vk page-xy)
          over-canvas? (boolean (and target (instance? js/Element target) (.closest target "[data-wc=canvas-overlay]")))]
      (add/update-placeholder-pos db vk pos over-canvas?))))

(flow/reg-event ::update-placeholder-pos update-placeholder-pos)

(defn preadd-leave-canvas
  "Original: y3."
  [db & _]
  (placeholder/set-placeholder-visible db false))

(flow/reg-event ::preadd-leave-canvas preadd-leave-canvas)

(defmulti resizable-width?
  "Original: px (board.object.model)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod resizable-width? :default [_] true)
(defmethod resizable-width? :text [_] true)

(defmulti resizable-height?
  "Original: qx (board.object.model)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod resizable-height? :default [_] true)
(defmethod resizable-height? :text [_] false)

(defmulti lock-aspect?
  "Whether a dragged-out object keeps its aspect: as it does when resized (a sticky
  note doesn't). Original: k7b."
  (fn [object] (get-in object [:data :object-type])))
(defmethod lock-aspect? :default [object] (resize/lock-aspect? object))

(defmulti min-size
  "The smallest a dragged-out object is: the smallest it resizes to, 24 by 24
  for a type without one. Original: ux (board.object.model/min-object-size)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod min-size :default [object] (or (resize/min-size object) {:width 24 :height 24}))

(defmulti on-add-move
  "The placeholder as it is dragged out to its size: a table counts its
  rows and columns."
  (fn [object] (get-in object [:data :object-type])))
(defmethod on-add-move :default [object] object)
;; A shape or a sticky dragged out keeps the size it was drawn at as its ideal size (what its
;; text, which grows it, is measured against). Original: the resize it is sized by (W9e).
(doseq [t [:shape :simple-note]]
  (defmethod on-add-move t [object]
    (assoc-in object [:data :ideal-size] (select-keys (get-in object [:data :rect]) [:width :height]))))

(defmulti starts-at-press?
  "Whether a dragged-out object's corner is where the press was, not where its
  placeholder was (an overlay, which covers what is dragged over). Original:
  the :w-overlay method of K1f."
  (fn [object] (get-in object [:data :object-type])))
(defmethod starts-at-press? :default [_] false)

(defmulti dragged-placeholder
  "The placeholder as a type of its own draws it out between the press
  (`start-page-pos`) and the pointer, or nil to size it from its corner as
  add-move does. Original: the methods of add-move (K1f) and a type's own drag
  (a line's: board.wireframe.divider.endpoint)."
  (fn [_db _vk object _start-page-pos _info] (get-in object [:data :object-type])))
(defmethod dragged-placeholder :default [_ _ _ _ _] nil)

(defn add-move
  "Sizes the placeholder while dragging from where the press was; a dragged-out
  object isn't autosized. Original: J1f."
  [db vk start-page-pos start-rect {:keys [page-xy shift?] :as info}]
  (let [moved? (or (>= (js/Math.abs (- (:x page-xy) (:x start-page-pos))) 4)
                   (>= (js/Math.abs (- (:y page-xy) (:y start-page-pos))) 4))
        object (placeholder/placeholder-object db)
        drawn (when (and moved? object) (dragged-placeholder db vk object start-page-pos info))]
    (cond
      drawn
      (-> (placeholder/set-placeholder-dragging db true)
          (placeholder/update-placeholder-object (update drawn :data dissoc :autosize) :visible? true))

      (and moved? object)
      (let [pos (add/snap-point db vk (flow/sub db ::viewport/window->board-pos vk page-xy) (:item-id object))
            press (when (starts-at-press? object)
                    (select-keys (flow/sub db ::viewport/window->board-pos vk start-page-pos) [:x :y]))
            start-rect (merge start-rect press)
            dx (- (:x pos) (:x start-rect))
            dy (- (:y pos) (:y start-rect))
            r (merge (get-in object [:data :rect]) press)
            {min-w :width min-h :height} (min-size object)
            width (if (resizable-width? object) (max dx min-w) (:width r))
            height (cond
                     (not (resizable-height? object)) (:height r)
                     (lock-aspect? object) (* width (/ (:height r) (:width r)))
                     shift? width
                     :else (max dy min-h))]
        (-> (placeholder/set-placeholder-dragging db true)
            (placeholder/update-placeholder-object (-> object
                                                       (assoc-in [:data :rect] (assoc r :width width :height height))
                                                       (update :data dissoc :autosize :arrow-position)
                                                       on-add-move)
                                                   :visible? true)))
      :else db)))

(flow/reg-event ::add-move' add-move)

(defmulti edit-on-add?
  "Whether a new object opens for text editing. Original: v3."
  (fn [object] (get-in object [:data :object-type])))
(defmethod edit-on-add? :default [_] false)
(defmethod edit-on-add? :simple-note [_] true)
(defmethod edit-on-add? :shape [_] true)
(defmethod edit-on-add? :text [_] true)
(defmethod edit-on-add? :connector [_] true)
(defmethod edit-on-add? :frame [_] true)
(defmethod edit-on-add? :mindmap [_] true)

;; Whether the text of a new object starts out selected, so typing replaces it.
(defmulti autoselect-on-add?
  "Original: autoselect-on-add? (H1f)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod autoselect-on-add? :default [_] false)
(doseq [t [:frame :mindmap :w-annotation :w-group :w-tabs :w-tooltip :w-tag :w-button :sd-actor]]
  (defmethod autoselect-on-add? t [_] true))

(defmulti on-tool-used
  "Original: E1f (board.tool.state/on-tool-used)."
  (fn [_db tool] (:type tool)))
(defmethod on-tool-used :default [db _] db)

;; Original: E1f :shape. The toolbar then shows this shape for the shape tool.
(defmethod on-tool-used :shape [db {:keys [shape-type]}]
  (assoc db :board.flowchart.tools.state/selected-shape-type shape-type))

(defn add-finish
  "Adds the placeholder, selects it and starts editing it. Original: I1f."
  [db vk]
  (if-let [object (placeholder/placeholder-object db)]
    (let [active (tool/active-pri-tool db)
          db (placeholder/add-placeholder-object db)
          id (:item-id object)
          added (get-in db [:items (:parent-id object) :woc :items id])
          db (-> (selection/select-object db vk added)
                 (undo/reg-checkpoint :operation :undo/add))
          ;; Editing starts with the text in view.
          db (if (edit-on-add? added)
               (-> (viewport/scroll-object-into-view db vk added :text-rect? true)
                   (input/set-input-object-id id vk :force? true :first-edit? true
                                          :autoselect (when (autoselect-on-add? added) :all)))
               db)]
      (-> (on-tool-used db active)
          (tool/unset-pri-tool)
          (assoc :board.canvas.state/mouse-down-context nil)
          (placeholder/set-placeholder-dragging false)
          (resize/set-resizing-object nil)))
    (tool/unset-pri-tool db)))

(flow/reg-event ::add-finish add-finish)

(defmulti start-event
  "The event a press dispatches as it starts placing an object of this type,
  if the type has one of its own (an annotation: board.wireframe.annotation
  .state/add-start)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod start-event :default [_] nil)

(defmulti finish-event
  "The event that adds the placeholder on the release: add-finish unless the
  type has one of its own."
  (fn [object] (get-in object [:data :object-type])))
(defmethod finish-event :default [_] ::add-finish)

(defn start-placement!
  "A press with a placement tool. Original: x3."
  [vk ^js e]
  (when (zero? (.-button e))
    ;; A pointer move queued just before the press still has to place the
    ;; placeholder (a quick move-and-click would otherwise use a stale spot).
    (flow/flush!)
    (when-let [object (placeholder/placeholder-object @flow/app-db)]
      (when-not (number? (get-in object [:data :rect :x]))
        (flow/dispatch-sync ::update-placeholder-pos vk {:page-xy (viewport/page-pos e) :target (.-target e)}))
      (reset! pressed? true)
      (when-let [event (start-event object)] (flow/dispatch-sync event vk))
      (let [start (viewport/page-pos e)
            start-rect (get-in (placeholder/placeholder-object @flow/app-db) [:data :rect])
            listeners (atom nil)
            on-move (fn [^js e]
                      (flow/dispatch-sync ::add-move' vk start start-rect
                                          {:page-xy (viewport/page-pos e) :shift? (.-shiftKey e)} :quiet))
            on-up (fn [^js e]
                    (when (zero? (.-button e))
                      (reset! pressed? false)
                      (flow/dispatch-sync (finish-event (placeholder/placeholder-object @flow/app-db)) vk)
                      (doseq [[t h] @listeners] (.removeEventListener js/window t h))))]
        (reset! listeners {"mousemove" on-move "mouseup" on-up})
        (doseq [[t h] @listeners] (.addEventListener js/window t h))
        (.stopPropagation e)
        nil))))

(doseq [t [:simple-note :shape :text :frame :mindmap :w-divider]]
  (defmethod tool-views/tool-mouse-move t [db _ vk info] (update-placeholder-pos db vk info))
  (defmethod tool-views/tool-mouse-leave t [db _ _ _] (preadd-leave-canvas db))
  (defmethod tool-views/tool-mouse-down t [_ vk e] (start-placement! vk e)))
