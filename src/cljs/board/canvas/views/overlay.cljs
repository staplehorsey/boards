(ns board.canvas.views.overlay
  "The layer above the board canvas that takes the pointer: presses on
  objects go to their handlers (board.canvas.events), presses on the empty
  board to the surface gesture machine; it draws the selection chrome in an
  SVG in board coordinates. Original: Ieh (main.js:319733), ceh/beh/aeh
  (main.js:319596-319620, 493651) and the mouse handlers feh/oeh/keh/qeh."
  (:require [app.context-menu.views :as context-menu]
            [board.attachment.deleted-overlay :as deleted-overlay]
            [board.debug.views.overlay :as debug-overlay]
            [common.clipboard.state]
            [board.canvas.events :as events]
            [board.canvas.views.contextmenu :as contextmenu]
            [board.canvas.pointer.views :as pointer]
            [board.canvas.state.overlay :as overlay]
            [board.canvas.views.touch :as touch]
            [board.history.state]
            [board.group.object.state]
            [board.freehand.state.eraser :as eraser]
            [board.guides.views :as guides-views]
            [board.hover.views :as hover-views]
            [board.placeholder.state]
            [board.toolbar.mode.state]
            [board.placeholder.views :as placeholder-views]
            [board.present.views :as present-views]
            [board.input.state]
            [board.hover.state :as hover]
            [board.object.state.moving]
            [board.selection.views :as selection-views]
            [board.state.access]
            [board.tool.state]
            [board.tool.views :as tool]
            [board.viewport.pan.state]
            [board.viewport.state :as viewport]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private overlay-class (str (gensym "canvas-overlay")))
(def ^:private drop-zone-class (str (gensym "drop-zone")))

(defn- page-pos [^js e] {:x (.-pageX e) :y (.-pageY e)})

(defn- board-pos [vk ^js e]
  (flow/sub @flow/app-db ::viewport/window->board-pos vk (page-pos e)))

(defn- event-info
  "Original: ONf."
  [^js e]
  {:page-xy (page-pos e) :target (.-target e) :shift? (.-shiftKey e) :ctrl? (.-ctrlKey e) :alt? (.-altKey e)
   :defmod? (or (.-metaKey e) (.-ctrlKey e)) :buttons (.-buttons e)})

(defn on-mouse-move'
  "The object under the pointer gets the move first (its hitboxes), then
  the active tool. Original: jeh."
  [db vk info]
  (if (= (:viewport-id vk) (get-in db [:board.viewport.pan.state/root :start-pan :viewport-id]))
    db
    (let [object (hover/active-top-hover-object db vk (:page-xy info))
          db (if object
               (events/on-mouse-move db vk object (flow/sub db ::viewport/window->board-pos vk (:page-xy info)))
               db)]
      (tool/tool-mouse-move db (tool/active-tool db) vk info))))

(flow/reg-event ::on-mouse-move' on-mouse-move')

(defn on-mouse-leave'
  "Original: peh."
  [db vk info]
  (let [db (viewport/set-pointer-over-canvas db vk false)]
    (if (get-in db [:board.viewport.pan.state/root :start-pan])
      db
      (tool/tool-mouse-leave db (tool/active-tool db) vk info))))

(flow/reg-event ::on-mouse-leave' on-mouse-leave')
(defn- on-mouse-down
  "Original: feh."
  [controller vk ^js e]
  ;; Events queued before the press (e.g. picking a tool on the toolbar) have
  ;; run in the original by now; our queue may lag behind under load.
  (flow/flush!)
  (flow/dispatch-sync ::viewport/set-pointer-over-canvas vk true :quiet)
  (flow/dispatch :board.object.state.moving/reset-fast-move)
  (let [db @flow/app-db]
    (if (flow/sub db ::overlay/pan-on-press? vk)
      (pointer/surface-press! controller e :pan-mode? true)
      (let [object (hover/active-top-hover-object db vk (page-pos e))
            input-id (flow/sub db :board.input.state/input-object-id)]
        ;; A press anywhere but on the object being edited ends the editing.
        (when (and input-id (not= input-id (:item-id object)))
          (flow/dispatch-sync :board.input.state/unset-input-object-id))
        (when object (events/on-mouse-down vk object e (board-pos vk e)))
        (when (and (not (.isPropagationStopped e))
                   (= :default (tool/tool-mouse-down (tool/active-tool @flow/app-db) vk e)))
          (pointer/surface-press! controller e))))))

(defn- on-mouse-up
  "Original: oeh."
  [vk ^js e]
  (tool/tool-mouse-up (tool/active-tool @flow/app-db) vk e)
  (when-not (.isPropagationStopped e)
    (when-let [object (hover/active-top-hover-object @flow/app-db vk (page-pos e))]
      (events/on-mouse-up vk object e (board-pos vk e)))))

(defn- on-click
  "Original: heh."
  [vk ^js e]
  (when-not (.isPropagationStopped e)
    (when-let [object (hover/active-top-hover-object @flow/app-db vk (page-pos e))]
      (events/on-click vk object e (board-pos vk e)))))

;; The toolbar modes that add something at a double click on empty canvas (a
;; card in the cards mode, a note in the notes mode). Returns true when it did.
;; Original: seh.
(defmulti canvas-double-click
  (fn [vk _e] (flow/sub @flow/app-db :board.toolbar.mode.state/toolbar-mode-for vk)))
(defmethod canvas-double-click :default [_ _] nil)

(defn- on-double-click
  "A double click on an object (groups aside) goes to it; otherwise the
  canvas's double click leaves the entered group. Not with a freehand tool,
  in pan mode or read-only. Original: teh, with seh's default."
  [vk ^js e]
  (let [db @flow/app-db]
    (when (and (not (flow/sub db :board.tool.state/active-freehand-tool?))
               (not (flow/sub db ::overlay/pan-on-press? vk))
               (flow/sub db :board.state.access/readwrite? vk))
      (when-let [object (hover/active-top-hover-object db vk (page-pos e))]
        (events/on-double-click vk object e))
      (when-not (.isPropagationStopped e)
        (or (canvas-double-click vk e)
            (flow/dispatch :board.group.object.state/exit-active-group vk))))))

(defn- on-window-mouse-move
  "Original: keh."
  [vk ^js e]
  (reset! viewport/pointer-window-pos (page-pos e))
  (flow/dispatch ::on-mouse-move' vk (event-info e) :quiet))

(defn- on-drag-over
  "Dropping is allowed where the board can be edited. Original: Aeh."
  [vk ^js e]
  (.preventDefault e)
  (.stopPropagation e)
  (set! (.. e -dataTransfer -dropEffect)
        (if (flow/sub @flow/app-db :board.state.access/readwrite? vk) "copy" "none")))

(defn- on-drag-enter-or-leave
  "Original: zeh, Beh."
  [^js e]
  (.preventDefault e)
  (.stopPropagation e))

(defn- on-drop
  "What is dropped on the board is added to it where it is dropped: files as
  attachments, other content as if pasted there (zQ through psd). Original: Ceh."
  [vk ^js e]
  (.stopPropagation e)
  (when (flow/sub @flow/app-db :board.state.access/readwrite? vk)
    (.preventDefault e)
    (let [data (.-dataTransfer e)
          files (vec (array-seq (.-files data)))
          html (.getData data "text/html")
          uri (.getData data "text/uri-list")
          text (let [t (.getData data "text/plain")] (if (seq t) t uri))
          pos (flow/sub @flow/app-db ::viewport/window->board-pos vk {:x (.-clientX e) :y (.-clientY e)})]
      (when (or (seq files) (seq html) (seq text))
        (flow/dispatch :common.clipboard.state/handle-paste vk {:files files :pos pos :html html :text text})))))

(defn svg-layer
  "An SVG in board coordinates over the canvas. Original: beh."
  [vk {:keys [class style]} & children]
  (let [zoom (<sub ::viewport/zoom vk)
        {:keys [x y]} (<sub ::viewport/stage-offset vk)]
    [:svg {:class (cx (css :position :absolute :top 0 :left 0 :width "100%" :height "100%" "us-4f9e728c us-4275dd15") class)
           :style style}
     (into [:g {:transform (str "scale(" (/ 1 zoom) " " (/ 1 zoom) ") translate(" (- x) " " (- y) ")")}]
           children)]))

(defn- layers
  "Original: aeh.
  The movement overlays (WOf) are sprites, see board.canvas.facets.movement.
  Other people's moving, selected and edited objects (ech) are drawn with their
  cursors by board.multiplayer.views/cursors (board.viewport.views).
  The videos' players (Ydh) and the image cropping (Hbh) are DOM and SVG over the
  board in board.viewport.views (board.video.views, board.image.crop.views), the
  debug overlay (Iah) is board.debug.views.overlay and the deleted attachments'
  notices (p$g) board.attachment.deleted-overlay."
  [vk]
  (let [history? (<sub :board.history.state/history-mode? (:pane-id vk))]
    [:<>
     ^{:key "placeholder"} [placeholder-views/placeholder-chrome vk]
     ;; The connector layers (ech) are board.multiplayer.views/cursors.
     ^{:key "connectors"} [:g]
     ^{:key "hover"} [hover-views/hover-layer vk]
     (when-not history?
       ^{:key "selection"}
       [:g {:class (when (<sub :board.viewport.pan.state/pan-mode? vk) [(css "& *" {:pointer-events :none})])}
        [selection-views/selection-layer vk]])
     (when (and (<sub :board.state.access/readwrite? vk) (not history?))
       ^{:key "guides"} [guides-views/guides-layer vk])
     (when-not history?
       ^{:key "measurement-guides"} [guides-views/measurement-guides vk])
     ^{:key "debug"} [:g [debug-overlay/debug-overlay vk]]
     ^{:key "present"} [present-views/highlight]
     ^{:key "deleted-attachments"} [deleted-overlay/deleted-attachments vk]
     ^{:key "eraser"} [eraser/eraser-circle vk]]))

(defn- svg-layers
  "Original: ceh."
  [vk]
  [svg-layer vk {:class (when (<sub :board.viewport.pan.state/pan-mode? vk) (css :pointer-events :none))}
   [layers vk]])

(defmulti overlay-component*
  "Components a tool can mount over the canvas. Original: Deh."
  (fn [component-id _props] component-id))
(defmethod overlay-component* :default [_ _] nil)

(defn- overlay-component
  "Original: Eeh."
  [vk]
  (when-let [{:keys [component-id component-props]} (<sub ::overlay/overlay-component vk)]
    [overlay-component* component-id component-props]))

(flow/reg-sub ::can-show-context-menu?
              ;; Original: ueh.
              (fn [{:keys [lock-board-ui? panning?]}] (and (not lock-board-ui?) (not panning?)))
              (fn [vk] {:lock-board-ui? [::viewport/lock-board-ui? vk] :panning? [:board.viewport.pan.state/start-pan]}))

(defn- on-context-menu
  "Original: veh."
  [vk ^js e]
  (.preventDefault e)
  (when (flow/sub @flow/app-db ::can-show-context-menu? vk)
    (context-menu/show! e ::contextmenu/board {:viewport-key vk})))

(defn overlay
  "Original: Ieh.
  The press, click and double click on objects (feh, heh, oeh, teh) are here, and
  the layers show for a restricted change as for any other (it only blurs).
  What is dropped on the canvas (Ceh, Aeh, zeh, Beh) is added to the board; the
  touch handlers (weh, xeh, yeh) are board.canvas.views.touch.
  TODO(port): dragging items of the sidebar onto the canvas (I1f, O1f, ZZe, NK):
  the original drops them as links to the item (boards-type link objects, which
  the link renderer does not make yet)."
  [vk active?]
  (let [controller (pointer/use-controller vk active?)
        el (react/use-ref nil)]
    (react/use-effect (fn [] (when-let [node (.-current el)] (touch/listen-overlay! node vk))) #js [(:viewport-id vk)])
    (react/use-effect
     (fn []
       (when active?
         (let [h #(on-window-mouse-move vk %)]
           (.addEventListener js/window "mousemove" h false)
           #(.removeEventListener js/window "mousemove" h false))))
     #js [active? (:viewport-id vk)])
    (react/use-effect (fn [] #(flow/dispatch ::overlay/clear-overlay-component vk)) #js [(:viewport-id vk)])
    [:div {:ref #(set! (.-current el) %)
           :on-mouse-enter #(flow/dispatch-sync ::viewport/set-pointer-over-canvas vk true :quiet)
           :on-mouse-down #(on-mouse-down controller vk %)
           :on-mouse-up #(on-mouse-up vk %)
           :on-click #(on-click vk %)
           :on-double-click #(on-double-click vk %)
           :on-context-menu #(on-context-menu vk %)
           :on-drag-enter on-drag-enter-or-leave
           :on-drag-leave on-drag-enter-or-leave
           :on-drag-over #(on-drag-over vk %)
           :on-drop #(on-drop vk %)
           :on-mouse-leave #(flow/dispatch ::on-mouse-leave' vk (event-info %))
           :data-wc "canvas-overlay"
           :style {:cursor (<sub ::overlay/mouse-cursor vk)}
           :class (cx overlay-class drop-zone-class
                      (css :position :absolute :inset 0 :width "100%" :height "100%" :user-select :none))}
     [:<> [svg-layers vk] [overlay-component vk]]]))
