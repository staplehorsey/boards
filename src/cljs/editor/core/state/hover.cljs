(ns editor.core.state.hover
  "The text block under the pointer or the caret. Original:
  editor.core.state.hover."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::hover-block-id ::hover-block-id)
(flow/reg-sub ::pointer-block-id ::pointer-block-id)
(flow/reg-event ::set-pointer-block-id
                ;; The block the pointer is at (the caret's is ::hover-block-id).
                (fn [db block-id] (cond-> db (not= block-id (::pointer-block-id db)) (assoc ::pointer-block-id block-id))))
(flow/reg-event ::set-hover-block-id (fn [db block-id] (assoc db ::hover-block-id block-id)))

(flow/reg-event ::set-hover-closest-block-id
                ;; The block nearest the pointer, for the block handle. Original: the
                ;; hover plugin's closest-block event.
                (fn [db block-id] (assoc db ::hover-closest-block-id block-id)))
