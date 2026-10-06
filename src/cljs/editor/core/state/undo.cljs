(ns editor.core.state.undo
  "Undo and redo inside the text editor (defmod-z, defmod-shift-z). The
  history is kept by the edits (editor.core.views.input/before-edit) and by
  the checkpoint events plugins and key bindings dispatch.
  Original: editor.core.state.undo (undo qdd, redo rdd, save-initial-selection
  sdd, reg-checkpoint SO)."
  (:require [editor.core.views.input :as input]
            [uni.flow :as flow]))

(defn undo
  "Original: qdd."
  [db vk object-id]
  (input/undo db vk object-id false))

(flow/reg-event ::undo undo)

(defn redo
  "Original: rdd."
  [db vk object-id]
  (input/undo db vk object-id true))

(flow/reg-event ::redo redo)

(flow/reg-event ::save-initial-selection
                (fn [db vk object-id selection] (input/save-initial-selection db vk object-id selection)))

(flow/reg-event ::reg-checkpoint
                (fn [db _vk object-id & _] (input/reg-checkpoint db object-id)))

(flow/reg-sub ::undoable?
              ;; Whether the editor of `object-id` has an edit to undo.
              (fn [db object-id]
                (let [h (get-in db [::input/undo object-id])]
                  (boolean (or (seq (:undo h)) (:dirty? h))))))

(flow/reg-sub ::redoable?
              (fn [db object-id] (boolean (seq (:redo (get-in db [::input/undo object-id]))))))
