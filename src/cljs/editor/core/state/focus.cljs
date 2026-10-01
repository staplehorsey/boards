(ns editor.core.state.focus
  "Which editor has the keyboard focus. Original: editor.core.state.focus."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::focused-editor-id ::focused-editor-id)
(flow/reg-event ::request-focus (fn [db editor-id] (assoc db ::focused-editor-id editor-id)))
(flow/reg-event ::clear-focus (fn [db & _] (dissoc db ::focused-editor-id)))

(defn set-dom-focus
  "Original: d8c (plugins' on-focus hooks run when focused)."
  [db editor-id focused?]
  (assoc-in db [::editors editor-id :dom-focus?] focused?))

(flow/reg-event ::set-dom-focus set-dom-focus)

(defn set-focus-dom-input-on-update
  "Original: f8c."
  [db editor-id v]
  (assoc-in db [::editors editor-id :focus-dom-input-on-update?] v))

(flow/reg-event ::set-focus-dom-input-on-update set-focus-dom-input-on-update)
