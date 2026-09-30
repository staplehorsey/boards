(ns board.viewport.main.state
  "Original: nK (main.js:212936)."
  (:require [board.viewport.state :as viewport]
            [uni.flow :as flow]))

;; The focused pane's viewport, else the selected file's backup viewport
;; (focused-pane-viewport-key already falls back to it).
(flow/reg-sub ::selected-file-viewport-key identity [::viewport/focused-pane-viewport-key])
