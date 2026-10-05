(ns board.canvas.state.overlay
  "The canvas overlay's cursor and its optional overlay component. Original:
  board.canvas.state.overlay (main.js:317611-317660, 493222-493270)."
  (:require [board.canvas.draw :as draw]
            [board.connector.state.move-anchor]
            [board.hover.state :as hover]
            [board.pointer.state.busy]
            [board.tool.state]
            [board.viewport-data.state :as data]
            [board.viewport.pan.state]
            [board.viewport.state :as viewport]
            [uni.flow :as flow]))

(def select-cursor
  "Original: k$g."
  "url('/s/images/cursor-select_5b0c3f3851e1004a3c00e538665934a3.svg') 4 3, auto")

(flow/reg-sub ::overlay-component (fn [d _] (:overlay-component d)) (fn [vk] [:board.viewport-data.state/viewport-data vk]))

(defn set-overlay-component [db vk component-id props]
  (data/update-viewport db vk assoc :overlay-component {:component-id component-id :component-props props}))

(defn clear-overlay-component [db vk]
  (data/update-viewport db vk dissoc :overlay-component))

(flow/reg-event ::set-overlay-component set-overlay-component)
(flow/reg-event ::clear-overlay-component clear-overlay-component)

(flow/reg-sub ::tool-mouse-cursor
              (fn [{:keys [active-pri-tool active-sec-tool]}] (or (:cursor active-pri-tool) (:cursor active-sec-tool)))
              {:active-pri-tool [:board.tool.state/active-pri-tool] :active-sec-tool [:board.tool.state/active-sec-tool]})

(flow/reg-sub ::pan-mouse-cursor
              (fn [{:keys [panning? pan-mode? can-pan?]}]
                (cond panning? :grabbing
                      ;; TODO(port): can-click-through-pan? (a$g).
                      (and pan-mode? can-pan?) :grab))
              (fn [vk] {:panning? [:board.viewport.pan.state/start-pan]
                        :pan-mode? [:board.viewport.pan.state/pan-mode? vk]
                        :can-pan? [:board.viewport.state/can-pan? vk]}))

;; The object's own cursor under the pointer, unless a pointer operation is
;; under way (l$g's j$g on the active top hover object, deh).
(flow/reg-sub ::object-mouse-cursor
              (fn [db vk]
                (when-not (flow/sub db :board.pointer.state.busy/pointer-busy?)
                  (when-let [p @viewport/pointer-window-pos]
                    (when (flow/sub db ::viewport/pointer-over-canvas? vk)
                      (when-let [object (hover/active-top-hover-object db vk p)]
                        (draw/cursor vk object (flow/sub db ::viewport/window->board-pos vk p))))))))

(flow/reg-sub ::mouse-cursor
              ;; Original: l$g; :move while dragging a connector's end, then the
              ;; hovered object's cursor (:pointer over a link or checkbox).
              (fn [{:keys [pan-mouse-cursor tool-mouse-cursor moving-anchor object-mouse-cursor]}]
                (or pan-mouse-cursor tool-mouse-cursor (when moving-anchor :move) object-mouse-cursor select-cursor))
              (fn [vk] {:pan-mouse-cursor [::pan-mouse-cursor vk] :tool-mouse-cursor [::tool-mouse-cursor]
                        :moving-anchor [:board.connector.state.move-anchor/moving-anchor]
                        :object-mouse-cursor [::object-mouse-cursor vk]}))
