(ns board.wireframe.button.state
  "The editor plugin of a wireframe button: its label is one line, so Enter
  breaks no line. Original: board.wireframe.button.state (plugin efm; its
  Enter method main.js:505808)."
  (:require [board.editor.plugins :as editor-plugins]
            [editor.plugin.behavior :as behavior]))

(def plugin {:id :board.wireframe.button.state/plugin})

(defmethod editor-plugins/make-object-type-plugin :w-button [_] plugin)

(defmethod behavior/on-key-down-shared [:board.wireframe.button.state/plugin "enter"]
  [_ _ctx ^js e]
  (.preventDefault e)
  true)
