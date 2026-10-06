(ns editor.selection.plugin.contextbar.formatting.model
  "The plugin whose context bar content formats the selection (marks,
  lists, links). Original: editor.selection.plugin.contextbar.formatting.model
  (selection-contextbar-formatting DRd, xZd; its selection-contextbar-content*
  method is main.js:455736).
  The board's context bar (board.contextbar) draws these controls for the
  object being edited; the doc page's bar is
  editor.selection.plugin.contextbar.formatting.views.")

(def plugin
  {:id :editor.selection.plugin.contextbar.formatting.model/selection-contextbar-formatting})
