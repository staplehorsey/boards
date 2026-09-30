(ns board.text.object.state
  "The text tool. Original: zZg (main.js:469575-469593)."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :text [k]
  {:key k :type :text :icon :obj-text-20 :cursor "text" :tooltip "Text" :shortcut ["T"] :no-object-select? true})

;; TODO(port): the placement preview object (sN) and the
;; :toolbar-item-select tracking.
(flow/reg-event ::select-text-tool (fn [db & _] (tool/select-pri-tool db :text)))
