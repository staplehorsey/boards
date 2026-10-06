(ns editor.plugin.views
  "What editor plugins add to the editor's view. Original: editor.plugin.views
  (plugin-css, selection-contextbar-content*; main.js:452253-452270)."
  (:require [editor.plugin.hooks :as hooks]))

(defmulti plugin-css
  "The CSS rules a plugin adds to the editor (hiccup rules), or nil."
  (fn [plugin] (:id plugin)))

(defmethod plugin-css :default [_] nil)

(defmulti selection-contextbar-content*
  "What a plugin puts in the context bar over a selection, or nil."
  (fn [plugin & _] (:id plugin)))

(defmethod selection-contextbar-content* :default [_ & _] nil)

(defn css-of
  "The CSS rules of the plugins of editor `editor-id`."
  [editor-id]
  (keep plugin-css (hooks/plugins editor-id)))
