(ns board.editor.plugins
  "The plugin of an object type's editor. Original: board.editor.plugins
  (make-object-type-plugin IU, main.js:452087).")

(defmulti make-object-type-plugin
  "The plugin that adds an object type's own behaviour to its editor (by
  object type), or nil. Original: IU. The mind map node's (Tab and Enter
  add nodes: board.mindmap.state.editor), the table's (board.table.edit), the
  wireframe button's and tabs' (board.wireframe.button.state and .tabs.state)
  and the plan objects' (board.plan.editor: note, task, stack, attachment) are
  made. (The wireframe dropdown, group, input, slider and tag are not objects
  of this port.)"
  identity)

(defmethod make-object-type-plugin :default [_] nil)
