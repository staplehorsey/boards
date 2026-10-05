(ns editor.core.state.undo
  "Undo and redo inside the text editor (defmod-z, defmod-shift-z). The
  history is kept by the edits (editor.core.views.input/before-edit).
  Original: editor.core.state.undo (undo qdd, redo rdd)."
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
