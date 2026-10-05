(ns editor.core.state.dimensions
  "Measured geometry of an editor (content, blocks, caret). Original:
  editor.core.state.dimensions (main.js:219371)."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::dims (fn [db _ editor-id] (get-in db [::dims editor-id])))
(flow/reg-sub ::block-rects (fn [db _ editor-id] (get-in db [::dims editor-id :block-rects])))
(flow/reg-sub ::block-rect (fn [db _ editor-id block-id] (get-in db [::dims editor-id :block-rects block-id])))
(flow/reg-sub ::caret-rect (fn [db _ editor-id] (get-in db [::dims editor-id :caret-rect])))
(flow/reg-sub ::measured-editor (fn [db _ editor-id] (some? (get-in db [::dims editor-id]))))

(defn update-dims
  "Keeps what the editor measured: its :editor-rect, the :block-rects of
  its blocks and the :caret-rect, in its own coordinates; a measure
  replaces those it has. Original: $9c.
  TODO(port): the selection rects, line rects and the scale."
  [db editor-id dims]
  (update-in db [::dims editor-id] merge dims))

(flow/reg-event ::update-dims update-dims)
