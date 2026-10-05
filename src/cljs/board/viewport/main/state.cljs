(ns board.viewport.main.state
  "Original: nK (main.js:212936)."
  (:require [board.viewport.state :as viewport]
            [uni.flow :as flow]))

;; The focused pane's viewport, else the selected file's backup viewport
;; (focused-pane-viewport-key already falls back to it).
(flow/reg-sub ::selected-file-viewport-key identity [::viewport/focused-pane-viewport-key])

(flow/reg-event ::scroll-object-into-view
                ;; Scrolls the selected file's viewport. Original: VWe.
                (fn [db object & {:as opts}]
                  (apply viewport/scroll-object-into-view db (flow/sub db ::selected-file-viewport-key) object
                         (mapcat identity opts))))
