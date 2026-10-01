(ns editor.core.state.focus
  "Which editor has the keyboard focus. Original: editor.core.state.focus."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::focused-editor-id ::focused-editor-id)
(flow/reg-event ::request-focus (fn [db editor-id] (assoc db ::focused-editor-id editor-id)))
(flow/reg-event ::clear-focus (fn [db & _] (dissoc db ::focused-editor-id)))
