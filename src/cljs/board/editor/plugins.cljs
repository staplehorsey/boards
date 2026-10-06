(ns board.editor.plugins
  "The plugin of an object type's editor. Original: board.editor.plugins
  (make-object-type-plugin IU, main.js:452087).")

(defmulti make-object-type-plugin
  "The plugin that adds an object type's own behaviour to its editor (by
  object type), or nil. Original: IU. The mind map node's (Tab and Enter
  add nodes: board.mindmap.state.editor), the table's (board.table.edit), the
  wireframe button's and tabs' (board.wireframe.button.state and .tabs.state)
  are made.
  TODO(port): the plugins of the attachment (board.attachment.state/plugin),
  the note (board.plan.note.state: Enter adds a note), the task
  (board.plan.task.state: Enter adds a card beside, or in its stack) and the
  stack, which belong to those objects' ports, and the wireframe dropdown,
  group, input, slider and tag."
  identity)

(defmethod make-object-type-plugin :default [_] nil)
