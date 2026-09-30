(ns board.object.state
  "Board objects in a board's working copy: the z-order index and lookups."
  (:require [items.state]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(flow/reg-sub ::object-index (fn [woc _] (:object-index woc)) (fn [file-id] [:items.state/parent-woc file-id]))
(flow/reg-sub ::ordered-object-ids (fn [index _] (vindex/ordered-ids index)) (fn [file-id] [::object-index file-id]))
(flow/reg-sub ::initial-zoom-object (fn [woc _] (::initial-zoom-object woc)) (fn [file-id] [:items.state/parent-woc file-id]))

(defn set-initial-zoom-object [db file-id object-id]
  (assoc-in db [:items file-id :woc ::initial-zoom-object] object-id))
(flow/reg-event ::set-initial-zoom-object set-initial-zoom-object)
