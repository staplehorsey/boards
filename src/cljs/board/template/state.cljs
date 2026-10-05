(ns board.template.state
  "Templates in the board toolbar. Original: the :add-template pri-tool (main.js:491325)."
  (:require [board.tool.state :as tool]
            [common.shortcut :as shortcut]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :add-template [k]
  {:key k :type :add-template :icon :template-20 :tooltip "Template" :shortcut [(shortcut/key-label "defmod") (shortcut/key-label "alt") "T"]})

;; TODO(port): hidden for template files and some plans (hYf).
(flow/reg-sub ::show-pri-tool? (constantly true))

;; TODO(port): the template browser dialog.
(flow/reg-event ::open-template-dialog (fn [db & _] db))
