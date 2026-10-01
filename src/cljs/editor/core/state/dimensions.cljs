(ns editor.core.state.dimensions
  "Measured geometry of an editor (content, blocks, caret). Original:
  editor.core.state.dimensions (main.js:219371)."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::dims (fn [db _ editor-id] (get-in db [::dims editor-id])))
(flow/reg-sub ::measured-editor (fn [db _ editor-id] (some? (get-in db [::dims editor-id]))))

(defn update-dims
  "Original: $9c.
  TODO(port): the block, caret and selection rects; the minimal editor
  measures only its own box."
  [db editor-id dims]
  (assoc-in db [::dims editor-id] dims))

(flow/reg-event ::update-dims update-dims)
