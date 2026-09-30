(ns board.freehand.state
  "The freehand drawing tool. Original: a6 (main.js:490315-490400)."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :freehand [k]
  {:key k :type :freehand :icon :pen-outline-20 :tooltip "Freehand drawing" :shortcut ["H"] :no-object-select? true})

;; TODO(port): the placement preview object (the pen style and saved default style) and the
;; :toolbar-item-select tracking.
(flow/reg-event ::select-freehand-tool (fn [db & _] (tool/select-pri-tool db :freehand)))
