(ns board.frame.section.state
  "The section tool. Original: nWg (main.js:472936-472960)."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :section [k]
  {:key k :type :frame :icon :section-20 :tooltip "Section" :no-object-select? true :shortcut ["."]})

;; TODO(port): the placement preview object (sN) and the
;; :toolbar-item-select tracking.
(flow/reg-event ::select-section-tool (fn [db & _] (tool/select-pri-tool db :section)))
