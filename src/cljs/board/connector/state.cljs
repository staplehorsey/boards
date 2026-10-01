(ns board.connector.state
  "The connector tool. Original: COg and the :connector pri-tool (main.js:455964-456000)."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

;; TODO(port): the icon follows the saved connector style (pEd): straight or elbow.
(defmethod tool/pri-tool :connector [k]
  {:key k :type :connector :icon :connector-elbow-20 :tooltip "Connector" :shortcut ["C"] :no-object-select? true
   :cursor "url('/s/images/cursor-connector_a06d0d05acc77b3282d3df1c9962129b.svg') 11 11, crosshair"})

;; TODO(port): pressing again toggles straight/elbow; tracking.
(flow/reg-event ::select-connector-tool (fn [db & _] (tool/select-pri-tool db :connector)))
