(ns board.editor.state
  "The text editor of the object being edited (board.input.state): set up
  when the editor mounts, finished when it unmounts. Original:
  board.editor.state (initialize, teardown).
  TODO(port): the editor's own state (editor.core.*: blocks, selection,
  marks, spellcheck, the editor undo stack) — the minimal editor keeps the
  text in the object and the caret in the DOM."
  (:require [board.object.state.del :as del]
            [board.object.state.upd :as upd]
            [board.text.layout :as layout]
            [board.undo.state :as undo]
            [uni.flow :as flow]))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::editing (fn [root _] root) [::root])

(defn initialize
  "Original: initialize."
  [db {:keys [item-id viewport-key]}]
  (assoc db ::root {:object-id item-id :viewport-key viewport-key :text-before nil}))

(flow/reg-event ::initialize initialize)

(defn- empty-text? [object]
  (every? (comp empty? layout/block-text val) (get-in object [:data :content])))

(defmulti delete-when-empty?
  "Whether an object left without text is removed when editing ends."
  (fn [object] (get-in object [:data :object-type])))
(defmethod delete-when-empty? :default [_] false)
(defmethod delete-when-empty? :text [_] true)

(defmulti on-finish-editing
  "The object as editing ends."
  (fn [object] (get-in object [:data :object-type])))
(defmethod on-finish-editing :default [object] object)
;; An unnamed section keeps no label content.
(defmethod on-finish-editing :frame [object]
  (if (empty-text? object) (update object :data dissoc :content) object))

(defn teardown
  "Finishes editing: an empty text object goes away, and the edit becomes an
  undo checkpoint. Original: teardown."
  [db {:keys [item-id viewport-key]}]
  (let [object (get-in db [:items (:file-id viewport-key) :woc :items item-id])
        db (dissoc db ::root)]
    (cond
      (or (nil? object) (:deleted object)) db
      (and (delete-when-empty? object) (empty-text? object)) (del/delete-object db object)
      :else (let [finished (on-finish-editing object)
                  db (if (= finished object) db (upd/update-object db finished))]
              (undo/reg-checkpoint db :operation :undo/edit-text)))))

(flow/reg-event ::teardown teardown)
