(ns board.share.image.state
  "Takes a rendered board image to whoever asked for it. Original:
  board.share.image.state (get-image-callback)."
  (:require [uni.flow :as flow]))

(flow/reg-event ::get-image-callback
                ;; `callback` is a function of the db, which continues with the image.
                (fn [db callback] (callback db)))
