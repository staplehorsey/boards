(ns board.text.object.state
  "The text tool. Original: zZg (main.js:469575-469593)."
  (:require [board.movable.state.add :as add]
            [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :text [k]
  {:key k :type :text :icon :obj-text-20 :cursor "text" :tooltip "Text" :shortcut ["T"] :no-object-select? true})

;; TODO(port): the :toolbar-item-select tracking.
(flow/reg-event ::select-text-tool (fn [db & {:as opts}] (add/select-placement-tool db :text opts)))
