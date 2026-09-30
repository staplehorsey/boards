(ns items.new.state
  "Creating new items from the create-new modal."
  (:require [app.root.state]
            [uni.flow :as flow]))

;; TODO(port): the create-new modal (items.new.modal.*): board/doc/folder
;; choices, placement, and creation. Opens the modal view for now.
(defn show-new-item-modal [db opts]
  (update db :app.root.state/modals (fnil conj []) {:id :simple-create-new :opts opts}))

(flow/reg-event ::show-new-item-modal show-new-item-modal)
