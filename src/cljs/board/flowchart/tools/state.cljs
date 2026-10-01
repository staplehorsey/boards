(ns board.flowchart.tools.state
  "The shape tool. Original: A3 and the :shape pri-tool (main.js:479468-479500)."
  (:require [board.movable.state.add :as add]
            [board.tool.state :as tool]
            [uni.flow :as flow]))

(flow/reg-sub ::user-selected-shape-type ::selected-shape-type)
(flow/reg-sub ::selected-shape-type (fn [db] (or (::selected-shape-type db) :rect)))

;; TODO(port): per-shape tool info (v2f): icon, tooltip, secondary tool.
(defmethod tool/pri-tool :shape [[_ shape-type :as k]]
  {:key k :type :shape :shape-type shape-type :tooltip "Diagram shapes" :shortcut ["S"] :no-object-select? true})

;; The original also records a :toolbar-item-select usage event (AC); the
;; local app sends usage events nowhere.
(flow/reg-event ::select-shape-tool
                (fn [db shape-type & {:as opts}]
                  (let [db (cond-> db shape-type (assoc ::selected-shape-type shape-type))]
                    (add/select-placement-tool db [:shape (flow/sub db ::selected-shape-type)] opts))))
