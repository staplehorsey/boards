(ns items.new.state
  "Creating new items from the create-new modal."
  (:require [app.root.state]
            [uni.flow :as flow]))

;; TODO(port): the create-new modal (items.new.modal.*): board/doc/folder
;; choices, placement, and creation. Opens the modal view for now.
(defn show-new-item-modal [db opts]
  (app.root.state/push-modal db :simple-create-new opts))

(flow/reg-event ::show-new-item-modal show-new-item-modal)
