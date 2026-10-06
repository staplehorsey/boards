(ns editor.core.state.focus
  "Which editor has the keyboard focus. Original: editor.core.state.focus."
  (:require [editor.plugin.hooks :as hooks]
            [uni.flow :as flow]))

(flow/reg-sub ::focused-editor-id ::focused-editor-id)
(flow/reg-event ::request-focus (fn [db editor-id] (assoc db ::focused-editor-id editor-id)))
(flow/reg-event ::clear-focus (fn [db & _] (dissoc db ::focused-editor-id)))

(flow/reg-sub ::dom-focus? (fn [db editor-id] (get-in db [::editors editor-id :dom-focus?])))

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

(defn engage-editor
  "The editor takes the keyboard: it is engaged, and its plugins hear of it.
  Original: S4j (fS). The original leaves an editor that cannot write
  content (can-write-content?) alone; the read-only views here have no
  editor state at all."
  [db editor-id & _]
  (if (nil? editor-id)
    db
    (-> (assoc-in db [::editors editor-id :engaged?] true)
        (as-> db (hooks/run hooks/on-engage-hook db editor-id)))))

(flow/reg-event ::engage-editor engage-editor)

(defn disengage-editor
  "The editor lets go of the keyboard. Original: wJk (i8c)."
  [db editor-id & _]
  (-> (assoc-in db [::editors editor-id :engaged?] false)
      (as-> db (hooks/run hooks/on-disengage-hook db editor-id))))

(flow/reg-event ::disengage-editor disengage-editor)
