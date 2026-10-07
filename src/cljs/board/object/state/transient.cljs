(ns board.object.state.transient
  "The render copy of each board's objects, by board id then object id.
  Synced objects land here and the canvas draws from it; editing gestures
  upsert provisional versions."
  (:require [board.object.state.spatial :as spatial]
            [uni.flow :as flow]))

(flow/reg-sub ::objects ::objects)
(flow/reg-sub ::object (fn [objects parent-id object-id] (get-in objects [parent-id object-id])) [::objects])

(defn upsert [db {:keys [parent-id item-id] :as object}]
  (-> db
      (assoc-in [::objects parent-id item-id] object)
      (update-in [::spatial parent-id] spatial/add object)))

(defn remove-object [db {:keys [parent-id item-id]}]
  (-> db
      (update-in [::objects parent-id] dissoc item-id)
      (update-in [::spatial parent-id] spatial/remove-id item-id)))

(defn clear [db parent-id]
  (-> db (update ::objects dissoc parent-id) (update ::spatial dissoc parent-id)))

(defn near
  "The render copies of board `parent-id` around board point `pos`, within
  `margin` (see board.object.state.spatial/near)."
  [db parent-id pos margin]
  (spatial/near (get-in db [::spatial parent-id]) (get-in db [::objects parent-id]) pos margin))

(flow/reg-event ::upsert upsert)
(flow/reg-event ::remove-object remove-object)
(flow/reg-event ::clear clear)
(flow/reg-sub ::board-objects (fn [objects parent-id] (get objects parent-id)) [::objects])
