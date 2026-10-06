(ns board.mindmap.state.editor
  "The editor plugin of a mind map node: Tab adds a child node (shift-Tab goes
  to the parent), Enter adds a sibling below (mod-Enter above, alt-Enter a
  parent node; shift-Enter breaks the line). Original:
  board.mindmap.state.editor (plugin jOm; its on-key-down-shared methods
  main.js:491772-491795)."
  (:require [board.editor.plugins :as editor-plugins]
            [board.mindmap.state]
            [editor.core.state.input]
            [editor.plugin.behavior :as behavior]
            [uni.flow :as flow]))

(def plugin {:id :board.mindmap.state.editor/plugin})

(defmethod editor-plugins/make-object-type-plugin :mindmap [_] plugin)

(defn- mod? [^js e] (or (.-metaKey e) (.-ctrlKey e)))

(defmethod behavior/on-key-down-shared [:board.mindmap.state.editor/plugin "tab"]
  [_ {:keys [vk editor-id]} ^js e]
  (.preventDefault e)
  (flow/dispatch (if (.-shiftKey e) :board.mindmap.state/select-parent :board.mindmap.state/add-child-node) vk editor-id)
  true)

(defmethod behavior/on-key-down-shared [:board.mindmap.state.editor/plugin "enter"]
  [_ {:keys [vk editor-id]} ^js e]
  (cond
    (.-shiftKey e) nil
    (.-altKey e) (do (.preventDefault e)
                     (flow/dispatch :board.mindmap.state/add-parent-node vk editor-id)
                     true)
    (mod? e) (do (.preventDefault e)
                 (flow/dispatch :board.mindmap.state/add-sibling vk editor-id :before)
                 ;; The editor still takes the Enter (Qad), once the input has moved on.
                 (flow/dispatch :editor.core.state.input/insert-new-line-at-focus vk editor-id)
                 true)
    :else (do (.preventDefault e)
              (flow/dispatch :board.mindmap.state/add-sibling vk editor-id :after)
              true)))

(defmethod behavior/on-key-down-shared [:board.mindmap.state.editor/plugin "\\"]
  ;; The editor leaves the block type shortcut to the node. Original: the "\\" method.
  [_ _ctx ^js e]
  (when (mod? e) true))
