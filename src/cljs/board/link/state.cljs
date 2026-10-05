(ns board.link.state
  "The link tool. Original: the :link pri-tool (main.js:460875)."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :link [k]
  {:key k :type :link :icon :link-20 :tooltip "Link" :shortcut ["K"] :no-object-select? true})

;; TODO(port): blocked: the add link popup (add-board-link, "Search workspace or
;; enter any URL…") adds link objects, which are not ported; the original does
;; not select the tool here.
(flow/reg-event ::show-add-link (fn [db & _] db))
