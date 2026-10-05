(ns items.new.state
  "Creating new items from the create-new modal. Original: items.new.state
  (MV, main.js:236710-236745)."
  (:require [items.new.modal.state :as modal]
            [uni.flow :as flow]
            [workspace.state.get]))

(defn show-new-item-modal
  "Opens the create-new modal for `:location` (an item; by default the open
  folder, file's parent or private section), titled `:title`. Original: MV.
  Viewers can't create anything (the original tells them so)."
  [db {:keys [location title]}]
  (if (flow/sub db :workspace.state.get/editor?)
    (modal/show-modal db {:title title :location-id (or (:item-id location) (modal/default-location db))})
    db))

(flow/reg-event ::show-new-item-modal show-new-item-modal)
