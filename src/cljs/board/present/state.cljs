(ns board.present.state
  (:require [uni.flow :as flow]))

;; TODO(port): presenting (main.js:214688 B1c): the current slide's fill while presenting.
(flow/reg-sub ::background-color (constantly nil))
