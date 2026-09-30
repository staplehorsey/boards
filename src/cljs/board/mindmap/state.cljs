(ns board.mindmap.state
  "The mind map tool. Original: GMg (main.js:472718-472750)."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :mindmap [k]
  {:key k :type :mindmap :icon :obj-mind-map-horz-curvy-20 :tooltip "Mind map" :no-object-select? true :shortcut ["M"]})

;; TODO(port): the placement preview object (sN) and the
;; :toolbar-item-select tracking.
(flow/reg-event ::select-mindmap-tool (fn [db & _] (tool/select-pri-tool db :mindmap)))
