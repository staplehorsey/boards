(ns board.state.access
  "Whether the user may edit a board in a viewport. Original: kN (main.js:214783)."
  (:require [items.state.access]
            [workspace.state.get]
            [uni.flow :as flow]))

;; A workspace that used up its plan's object limit can't change its boards
;; (never the local library, which has no limits).
(flow/reg-sub ::readwrite?
              (fn [{:keys [can-write-content? limit-reached?]} vk]
                (boolean (and (not (:embed? vk)) (not limit-reached?) can-write-content?)))
              (fn [vk] {:can-write-content? [:items.state.access/can-write-content? (:file-id vk)]
                        :limit-reached? [:workspace.state.get/object-limit-reached?]}))
