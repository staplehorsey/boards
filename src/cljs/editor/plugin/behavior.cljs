(ns editor.plugin.behavior
  "What editor plugins do on the keyboard. A plugin binds keys by a method
  of on-key-down-shared on [plugin-id key]; a method returns truthy when it
  took the key. Original: editor.plugin.behavior (on-key-down-shared f$,
  main.js:451596)."
  (:require [editor.plugin.hooks :as hooks]))

(defn key-name
  "The key of keyboard event `e` as plugins name it (\"z\", \"enter\"). Original: QK."
  [^js e]
  (.toLowerCase (.-key e)))

(defmulti on-key-down-shared
  "Handles key down event `e` for `plugin` in the editor `ctx` (a map with
  :vk, :editor-id, :selection, :select-caret! and :caret-after!)."
  (fn [plugin _ctx e] [(:id plugin) (key-name e)]))

(defmethod on-key-down-shared :default [_ _ _] nil)

(defn handle-key-down
  "Whether a plugin of the editor took key down event `e`: the first that
  does stops the rest."
  [editor-id ctx ^js e]
  (boolean (some #(on-key-down-shared % ctx e) (hooks/plugins editor-id))))
