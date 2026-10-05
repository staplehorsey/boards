(ns items.trash.state
  (:require [items.state]
            [uni.flow :as flow]
            [workspace.state.get]))

(flow/reg-sub ::trash-id :trash-id [:workspace.state.get/active-workspace])
(flow/reg-sub ::trash identity [:items.state/item [::trash-id]])

(defn- removed? [item] (boolean (or (:deleted item) (get-in item [:data :removed]))))

(flow/reg-sub ::item-or-parent-removed?
              ;; Original: uG over the item's hierarchy (Agc), so an item in a
              ;; removed folder counts as removed.
              (fn [db item-id]
                (->> (iterate #(some->> (:parent-id %) (flow/sub db :items.state/item)) (flow/sub db :items.state/item item-id))
                     (take-while some?)
                     (take 100)
                     (some removed?)
                     boolean)))
