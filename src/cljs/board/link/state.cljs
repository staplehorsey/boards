(ns board.link.state
  "The link tool. Original: the :link pri-tool (main.js:460875)."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :link [k]
  {:key k :type :link :icon :link-20 :tooltip "Link" :shortcut ["K"] :no-object-select? true})

;; TODO(port): the add link popup; the original doesn't select the tool here.
(flow/reg-event ::show-add-link (fn [db & _] db))
