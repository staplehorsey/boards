(ns items.dnd.accept
  "Where dragged items can be dropped. Original: items.dnd.navitem.state
  (NAe, LAe, MAe, main.js:246762-246790)."
  (:require [items.model.tree :as tree]
            [items.state :as items]
            [items.state.tree :as items.tree]))

(defn can-accept-drop?
  "Whether the dragged items can be dropped `:pos` (:before, :after or :into)
  the :item (the parent they would end up in). Original: NAe."
  [{:keys [item dragged-item-ids db]}]
  (boolean
   (and (map? item)
        (tree/can-parent? item)
        ;; Original: LAe.
        (every? #(tree/can-be-child? (items/get-item db %) item) dragged-item-ids)
        ;; Original: MAe.
        (every? (fn [id] (and (not= id (:item-id item))
                              (not (items.tree/ancestor? db id item))
                              (:parent-id (items/get-item db id))))
                dragged-item-ids))))
