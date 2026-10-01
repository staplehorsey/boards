(ns board.plan.task.state
  "The card tool of the card mode. Original: main.js:473886 and
  :board.plan.task.state/select-task-tool.
  TODO(port): task cards (object type :task) and placing them."
  (:require [board.movable.state.add :as add]
            [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :task [k]
  {:key k :type :task :icon :obj-card-outline-20 :tooltip "Add card" :shortcut ["A"] :cursor add/crosshair-cursor
   :no-object-select? true})

(flow/reg-event ::select-task-tool (fn [db & {:as opts}] (apply tool/select-pri-tool db :task (mapcat identity opts))))
