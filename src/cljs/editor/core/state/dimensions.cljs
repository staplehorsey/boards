(ns editor.core.state.dimensions
  "Measured geometry of an editor (content, blocks, caret). Original:
  editor.core.state.dimensions (main.js:219371)."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::dims (fn [db editor-id] (get-in db [::dims editor-id])))
(flow/reg-sub ::block-rects (fn [db editor-id] (get-in db [::dims editor-id :block-rects])))
(flow/reg-sub ::block-rect (fn [db editor-id block-id] (get-in db [::dims editor-id :block-rects block-id])))
(flow/reg-sub ::caret-rect (fn [db editor-id] (get-in db [::dims editor-id :caret-rect])))
(flow/reg-sub ::selection-rects (fn [db editor-id] (get-in db [::dims editor-id :selection-rects])))
(flow/reg-sub ::cursor-focus-rects (fn [db editor-id] (get-in db [::dims editor-id :cursor-focus-rects])))
(flow/reg-sub ::cursor-anchor-rects (fn [db editor-id] (get-in db [::dims editor-id :cursor-anchor-rects])))
(flow/reg-sub ::content-rect (fn [db editor-id] (get-in db [::dims editor-id :content-rect])))
(flow/reg-sub ::measured-orientation (fn [db editor-id] (get-in db [::dims editor-id :measured-orientation])))
(flow/reg-sub ::scale
              ;; How much the editor is scaled on screen (the board's zoom). Original: the
              ;; scale of the editor's measured rect against its own width.
              (fn [db editor-id] (or (get-in db [::dims editor-id :scale]) 1)))
(flow/reg-sub ::block-metrics
              ;; The font metrics of each block type's hidden sample. Original: Ldd (block-metrics).
              (fn [db editor-id] (get-in db [::dims editor-id :block-metrics])))
(flow/reg-sub ::block-font-metrics
              ;; The font metrics of block type `tag`. Original: block-font-metrics.
              (fn [db editor-id tag] (get-in db [::dims editor-id :block-metrics tag])))
(flow/reg-sub ::measured-editor (fn [db editor-id] (some? (get-in db [::dims editor-id]))))

(defn update-dims
  "Keeps what the editor measured: its :editor-rect, the :block-rects of
  its blocks and the :caret-rect, in its own coordinates; a measure
  replaces those it has. Also kept when measured: the :selection-rects of
  the selected text, the :cursor-anchor-rects and :cursor-focus-rects (the
  line the selection's ends are on), the :content-rect and
  :inner-content-width, the :measured-orientation of the focus and the
  :scale. Original: $9c."
  [db editor-id dims]
  (update-in db [::dims editor-id] merge dims))

(flow/reg-event ::update-dims update-dims)
