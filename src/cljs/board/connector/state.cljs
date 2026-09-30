(ns board.connector.state
  "The connector tool. Original: COg and the :connector pri-tool (main.js:455964-456000)."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

;; TODO(port): the icon follows the saved connector style (pEd): straight or elbow.
(defmethod tool/pri-tool :connector [k]
  {:key k :type :connector :icon :connector-elbow-20 :tooltip "Connector" :shortcut ["C"] :no-object-select? true})

;; TODO(port): pressing again toggles straight/elbow; tracking.
(flow/reg-event ::select-connector-tool (fn [db & _] (tool/select-pri-tool db :connector)))
