(ns board.state.access
  "Whether the user may edit a board in a viewport. Original: kN (main.js:214783)."
  (:require [items.state.access]
            [uni.flow :as flow]))

;; TODO(port): the original also checks :workspace.state.get/object-limit-reached?
;; (plan object limits), which never applies to the local library.
(flow/reg-sub ::readwrite?
              (fn [can-write-content? vk] (boolean (and (not (:embed? vk)) can-write-content?)))
              (fn [vk] [:items.state.access/can-write-content? (:file-id vk)]))
