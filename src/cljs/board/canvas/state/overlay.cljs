(ns board.canvas.state.overlay
  "The canvas overlay's cursor and its optional overlay component. Original:
  board.canvas.state.overlay (main.js:317611-317660, 493222-493270)."
  (:require [board.input.state]
            [board.tool.state]
            [board.viewport-data.state :as data]
            [board.viewport.pan.state]
            [board.viewport.state]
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

(flow/reg-sub ::mouse-cursor
              ;; TODO(port): the moving-anchor :move cursor and per-object hover cursors (j$g).
              ;; The text cursor shows over the object being edited (the original's
              ;; per-object cursor, j$g); approximated as whenever text is edited.
              (fn [{:keys [pan-mouse-cursor tool-mouse-cursor input-active?]}]
                (or pan-mouse-cursor tool-mouse-cursor (when input-active? "text") select-cursor))
              (fn [vk] {:pan-mouse-cursor [::pan-mouse-cursor vk] :tool-mouse-cursor [::tool-mouse-cursor]
                        :input-active? [:board.input.state/input-active?]}))
