(ns board.editor.plugins
  "The plugin of an object type's editor. Original: board.editor.plugins
  (make-object-type-plugin IU, main.js:452087).")

(defmulti make-object-type-plugin
  "The plugin that adds an object type's own behaviour to its editor (by
  object type), or nil. Original: IU.
  TODO(port): the object types' own plugins (connector labels, mind map
  nodes, tasks …) have no behaviour of their own here yet."
  identity)

(defmethod make-object-type-plugin :default [_] nil)
