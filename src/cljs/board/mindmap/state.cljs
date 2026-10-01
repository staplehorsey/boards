(ns board.mindmap.state
  "The mind map tool. Original: GMg (main.js:472718-472750)."
  (:require [board.movable.state.add :as add]
            [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :mindmap [k]
  {:key k :type :mindmap :icon :obj-mind-map-horz-curvy-20 :tooltip "Mind map" :no-object-select? true :shortcut ["M"]})

;; The original also records a :toolbar-item-select usage event (AC); the
;; local app sends usage events nowhere.
(flow/reg-event ::select-mindmap-tool (fn [db & {:as opts}] (add/select-placement-tool db :mindmap opts)))
