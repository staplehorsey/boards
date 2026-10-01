(ns board.plan.stack.state
  "The stack tool of the card mode. Original: main.js:474069 and
  :board.plan.stack.state/select-stack-tool.
  TODO(port): stacks (object type :stack) and placing them."
  (:require [board.movable.state.add :as add]
            [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :stack [k]
  {:key k :type :stack :icon :obj-stack-20 :tooltip "Add stack" :shortcut ["S"] :cursor add/crosshair-cursor
   :no-object-select? true})

(flow/reg-event ::select-stack-tool (fn [db & {:as opts}] (apply tool/select-pri-tool db :stack (mapcat identity opts))))
