(ns board.connector.state
  "The connector tool. Original: COg and the :connector pri-tool (main.js:455964-456000)."
  (:require [board.connector.state.add :as add]
            [board.tool.state :as tool]
            [reagent.ratom]
            [uni.flow :as flow]))

(defn- connector-mode
  "The saved mode, reactively while rendering (the toolbar follows it)."
  []
  (if reagent.ratom/*ratom-context*
    (flow/<sub ::add/user-connector-mode)
    (flow/sub @flow/app-db ::add/user-connector-mode)))

(defmethod tool/pri-tool :connector [k]
  ;; The icon follows the saved mode (pEd).
  {:key k :type :connector :icon (if (= :straight (connector-mode)) :connector-straight-20 :connector-elbow-20)
   :tooltip "Connector" :shortcut ["C"] :no-object-select? true
   :cursor "url('/s/images/cursor-connector_a06d0d05acc77b3282d3df1c9962129b.svg') 11 11, crosshair"})

;; TODO(port): the original sets a connector placeholder (V0d) when
;; selecting, and toggles only while that placeholder is visible (R2c).
(defn select-connector-tool
  "Selects the connector tool; when it is already active, switches between
  elbow and straight lines. Original: COg."
  [db & _]
  (if (= :connector (:key (flow/sub db ::tool/active-pri-tool)))
    (flow/dispatch-next db ::add/set-user-connector-mode
                        (if (= :elbow (flow/sub db ::add/user-connector-mode)) :straight :elbow))
    (tool/select-pri-tool db :connector)))

(flow/reg-event ::select-connector-tool select-connector-tool)
