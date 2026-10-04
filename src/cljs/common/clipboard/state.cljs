(ns common.clipboard.state
  "Pasting from the system clipboard: the surface under the paste takes the
  clipboard's content through ::paste hooks. Original: common.clipboard.state
  (handle-paste zQ, main.js:224251).
  TODO(port): text, images, files and links from outside the app."
  (:require [red.hooks :as hooks]
            [uni.flow :as flow]))

(defn handle-paste
  "`data` is the clipboard's {:html :text}. Original: zQ."
  [db target data]
  (hooks/apply-hooks db ::paste target data))

(flow/reg-event ::handle-paste handle-paste)
