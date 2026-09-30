(ns items.trash.state
  (:require [items.state]
            [uni.flow :as flow]
            [workspace.state.get]))

(flow/reg-sub ::trash-id :trash-id [:workspace.state.get/active-workspace])
(flow/reg-sub ::trash identity [:items.state/item [::trash-id]])

;; TODO(port): the original also checks ancestors (removed parent folders).
(flow/reg-sub ::item-or-parent-removed?
              (fn [item _] (boolean (or (:deleted item) (get-in item [:data :removed]))))
              (fn [item-id] [:items.state/item item-id]))
