(ns board.simple-note.state
  "The sticky note tool. Original: $5 (main.js:461599-461621)."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :simple-note [k]
  {:key k :type :simple-note :icon :obj-sticky-20 :tooltip "Sticky note" :no-object-select? true :shortcut ["N"]})

;; TODO(port): the placement preview object (sN) and the
;; :toolbar-item-select tracking.
(flow/reg-event ::select-simple-note-tool (fn [db & _] (tool/select-pri-tool db :simple-note)))
