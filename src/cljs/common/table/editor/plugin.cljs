(ns common.table.editor.plugin
  "The keys of the table editor's plugin (RZ, common.table.editor.state/plugin)
  while a cell is in input mode: Tab moves on to the next cell (shift-Tab to the
  one before) and Escape leaves input mode. Original: the plugin's
  on-key-down-shared methods (f$ on [RZ \"tab\"] and [RZ \"esc\"];
  main.js:500150-500160)."
  (:require [common.table.editor.state]
            [common.table.selection.views]
            [editor.core.state.hover]
            [editor.plugin.behavior :as behavior]
            [uni.flow :as flow]))

(defmethod behavior/on-key-down-shared [:common.table.editor.state/plugin "tab"]
  [_ {:keys [editor-id selection]} ^js e]
  (.preventDefault e)
  (flow/dispatch :editor.core.state.hover/set-hover-block-id (first (second selection)))
  (flow/dispatch-sync :common.table.selection.views/move-anchor-focus editor-id (if (.-shiftKey e) :prev :next))
  true)

;; Escape in input mode leaves it: the cell has the focus again, and Escape once
;; more selects the table (select-table).
(defmethod behavior/on-key-down-shared [:common.table.editor.state/plugin "escape"]
  [_ {:keys [editor-id]} ^js e]
  (flow/dispatch :editor.core.state.hover/set-hover-block-id nil)
  (flow/dispatch-sync :common.table.editor.state/exit-input-mode editor-id)
  (.stopPropagation e)
  true)
