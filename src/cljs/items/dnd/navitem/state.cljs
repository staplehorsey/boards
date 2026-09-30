(ns items.dnd.navitem.state
  "Hover and drag state for items in the navbar."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::hover-item-id ::hover-item-id)
(flow/reg-sub ::hover-item-id? (fn [hovered item-id] (= item-id hovered)) [::hover-item-id])

(defn set-hover-item-id [db item-id] (assoc db ::hover-item-id item-id))
(flow/reg-event ::set-hover-item-id set-hover-item-id)
