(ns board.object.state.transient
  "The render copy of each board's objects, by board id then object id.
  Synced objects land here and the canvas draws from it; editing gestures
  upsert provisional versions."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::objects ::objects)
(flow/reg-sub ::object (fn [objects parent-id object-id] (get-in objects [parent-id object-id])) [::objects])

(defn upsert [db {:keys [parent-id item-id] :as object}]
  (assoc-in db [::objects parent-id item-id] object))

(defn remove-object [db {:keys [parent-id item-id]}]
  (update-in db [::objects parent-id] dissoc item-id))

(defn clear [db parent-id]
  (update db ::objects dissoc parent-id))

(flow/reg-event ::upsert upsert)
(flow/reg-event ::remove-object remove-object)
(flow/reg-event ::clear clear)
(flow/reg-sub ::board-objects (fn [objects parent-id] (get objects parent-id)) [::objects])
