(ns board.wireframe.element.state
  "The wireframe components tool. Original: main.js:469995 (pri-tool) and
  :board.wireframe.element.state/select-element-tool.
  TODO(port): the components picker toolbar ([:tool :element]) and placing
  wireframe elements."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :element [k]
  {:key k :type :element :icon :obj-wireframe-objects-20 :tooltip "Components" :shortcut ["E"]})

(flow/reg-event ::select-element-tool (fn [db] (tool/select-pri-tool db :element)))
