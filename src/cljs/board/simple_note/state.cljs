(ns board.simple-note.state
  "The sticky note tool. Original: $5 (main.js:461599-461621)."
  (:require [board.movable.state.add :as add]
            [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :simple-note [k]
  {:key k :type :simple-note :icon :obj-sticky-20 :cursor add/crosshair-cursor :tooltip "Sticky note"
   :no-object-select? true :shortcut ["N"]})

;; TODO(port): the :toolbar-item-select tracking.
(flow/reg-event ::select-simple-note-tool (fn [db & {:as opts}] (add/select-placement-tool db :simple-note opts)))
