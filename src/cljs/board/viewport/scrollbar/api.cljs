(ns board.viewport.scrollbar.api
  "What other modules say about the board's scrollbars. Original:
  board.viewport.scrollbar.api (main.js:403709)."
  (:require [uni.flow :as flow]))

;; True while any contributing module hides the scrollbars (as when
;; presenting). Original: hide-scrollbars? (L0c).
(flow/reg-multi-sub ::hide-scrollbars? (fn [inputs] (boolean (some identity (vals inputs)))))
