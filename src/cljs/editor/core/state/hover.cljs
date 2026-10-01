(ns editor.core.state.hover
  "The text block under the pointer or the caret. Original:
  editor.core.state.hover."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::hover-block-id ::hover-block-id)
(flow/reg-event ::set-hover-block-id (fn [db block-id] (assoc db ::hover-block-id block-id)))
