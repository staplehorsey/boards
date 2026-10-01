(ns board.wireframe.frame.state
  "The wireframe frames tool (device frames). Original: main.js:474266 and
  :board.wireframe.frame.state/select-frame-tool.
  TODO(port): the frame picker toolbar and placing device frames."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :frame [k]
  {:key k :type :frame :icon :obj-wireframe-frames-20 :tooltip "Frames" :shortcut ["F"] :no-object-select? true})

(flow/reg-event ::select-frame-tool (fn [db] (tool/select-pri-tool db :frame)))
