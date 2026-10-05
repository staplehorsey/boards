(ns editor.core.state
  "The editor's content. Original: editor.core.state (main.js:393932)."
  (:require [editor.core.views.input :as input]
            [uni.flow :as flow]))

(defn update-editor-content
  "Saves the edited object `object-id` with (f object & args) as its content.
  Original: update-editor-content (eO)."
  [db vk object-id f & args]
  (if-let [o (input/object db vk object-id)]
    (input/update-content db vk (apply f o args))
    db))

(flow/reg-event ::update-editor-content update-editor-content)
