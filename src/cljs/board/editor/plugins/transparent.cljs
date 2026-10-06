(ns board.editor.plugins.transparent
  "The plugin that makes the editor's DOM invisible while the canvas draws
  the text. Original: board.editor.plugins.transparent (TSd, plugin-css bTm,
  main.js:452091, 452316).
  The port's editor shows its text itself (the canvas leaves the text of
  the object being edited to it), so the rules are not applied: the plugin
  is not in the editors' plugin list."
  (:require [editor.plugin.views :as views]))

(def plugin
  {:id :board.editor.plugins.transparent/transparent-plugin})

(def css
  "Original: bTm."
  ["&.transparent-dom-editor"
   ["*" {:color "transparent !important" :background-color "transparent !important"
         :text-decoration "none !important" :border-color "transparent !important"
         :box-shadow "none !important" :outline "none !important"}]])

(defmethod views/plugin-css :board.editor.plugins.transparent/transparent-plugin [_] css)
