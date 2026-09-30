(ns items.new.modal.state
  (:require [app.root.state]
            [uni.flow :as flow]))

(flow/reg-sub ::modal-open? (fn [modal-view-id] (= :simple-create-new modal-view-id)) [:app.root.state/modal-view-id])
