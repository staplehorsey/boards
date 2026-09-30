(ns board.toolbar.add-menu.s
  "The All tools menu. Original: the :add-menu pri-tool (main.js:491337)."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :add-menu [k]
  {:key k :type :add-menu :tooltip "All tools" :shortcut ["/"] :icon :add-square-outline-20})

;; TODO(port): the add menu content ([:tool :add-menu] toolbar) and its search.
(flow/reg-event ::open-add-menu (fn [db & _] (tool/select-pri-tool db :add-menu)))
