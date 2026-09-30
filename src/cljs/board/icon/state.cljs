(ns board.icon.state
  "The icon tool. Original: vXg (main.js:469688-469706)."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :icon [k]
  {:key k :type :icon :icon :icons-20 :tooltip "Icon" :shortcut ["X"]})

;; TODO(port): resets the board icon picker (:icon.state/reset-tool) first; tracking.
(flow/reg-event ::select-icon-tool (fn [db & _] (tool/select-pri-tool db :icon)))
