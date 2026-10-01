(ns board.frame.section.state
  "The section tool. Original: nWg (main.js:472936-472960)."
  (:require [board.movable.state.add :as add]
            [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :section [k]
  {:key k :type :frame :icon :section-20 :tooltip "Section" :cursor add/crosshair-cursor :no-object-select? true
   :shortcut ["."]})

;; TODO(port): the :toolbar-item-select tracking.
(flow/reg-event ::select-section-tool (fn [db & {:as opts}] (add/select-placement-tool db :section opts)))
