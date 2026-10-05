(ns editor.plugin.hooks
  "Lifecycle hooks editor plugins subscribe to. A plugin is a map with an
  :id; an editor's plugins are the ones its context was made with. Each
  hook is a multimethod on the plugin's id (the default leaves the state
  as it is), and running a hook folds the state through the plugins of the
  editor in order. Original: editor.plugin.hooks (main.js:218684, 447194:
  o6c runs each plugin's hook, n6c is its fold) and editor.plugin.behavior
  (transform-keyboard-input)."
  (:require [uni.flow :as flow]))

(defonce ^{:doc "Editor id -> its plugins [{:id …}]."} editor-plugins (atom {}))

(defn install
  "The plugins `plugins` start with editor `editor-id`."
  [editor-id plugins]
  (swap! editor-plugins assoc editor-id (vec plugins)))

(defn uninstall [editor-id]
  (swap! editor-plugins dissoc editor-id))

(defn plugins [editor-id] (get @editor-plugins editor-id))

(defn plugin-id [state plugin & _] (:id plugin))


(defmulti on-before-set-content-hook plugin-id)
(defmulti on-content-changed-hook plugin-id)
(defmulti on-checkpoint-hook plugin-id)
(defmulti on-selection-changed-hook plugin-id)
(defmulti on-insert-nodes-at-focus-hook plugin-id)
(defmulti on-insert-new-line-at-focus-hook plugin-id)
(defmulti on-set-cursor-click-hook plugin-id)
(defmulti on-dom-focus-hook plugin-id)
(defmulti on-engage-hook plugin-id)
(defmulti on-disengage-hook plugin-id)
(defmulti on-first-measure-hook plugin-id)
(defmulti transform-keyboard-input plugin-id)

(doseq [hook [on-before-set-content-hook on-content-changed-hook on-checkpoint-hook
              on-selection-changed-hook on-insert-nodes-at-focus-hook
              on-insert-new-line-at-focus-hook on-set-cursor-click-hook
              on-dom-focus-hook on-engage-hook on-disengage-hook on-first-measure-hook
              transform-keyboard-input]]
  (-add-method hook :default (fn [state _plugin & _] state)))

(defn run
  "`state` folded through the `hook` of each plugin of editor `editor-id`:
  (hook state plugin editor-id & args). Original: o6c."
  [hook state editor-id & args]
  (reduce (fn [state plugin] (apply hook state plugin editor-id args))
          state (plugins editor-id)))

(defn on-first-measure
  "The editor was measured for the first time. Original: q6c."
  [db editor-id]
  (run on-first-measure-hook db editor-id))

(flow/reg-event ::on-first-measure on-first-measure)
