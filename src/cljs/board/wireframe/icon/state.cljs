(ns board.wireframe.icon.state
  "The wireframe icon tool. Original: main.js:507070 and
  :board.wireframe.icon.state/select-icon-tool.
  TODO(port): the icon picker toolbar ([:tool :w-icon]) and placing icons."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :w-icon [k]
  {:key k :type :w-icon :icon :icons-20 :tooltip "Icon" :shortcut ["X"]})

(flow/reg-event ::select-icon-tool (fn [db] (tool/select-pri-tool db :w-icon)))
