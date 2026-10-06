(ns board.editor.plugin
  "The board editor's own plugin: the undo, select all and list shortcuts.
  Original: board.editor.plugin (plugin VSd; its on-key-down-shared methods
  main.js:452024-452060)."
  (:require [editor.core.state.hover]
            [editor.core.state.undo]
            [editor.core.state.upd :as upd]
            [editor.core.views.input :as input]
            [editor.plugin.behavior :as behavior]
            [editor.selection.move]
            [uni.flow :as flow]))

(def plugin
  {:id :board.editor.plugin/plugin})

(defn- mod? [^js e] (or (.-metaKey e) (.-ctrlKey e)))

(defmethod behavior/on-key-down-shared [:board.editor.plugin/plugin "z"]
  ;; The editor's own undo history. Original: the "z" method.
  [_ {:keys [vk editor-id caret-after!]} ^js e]
  (when (mod? e)
    (.preventDefault e)
    (flow/dispatch-sync (if (.-shiftKey e) :editor.core.state.undo/redo :editor.core.state.undo/undo) vk editor-id)
    (caret-after!)
    true))

(defmethod behavior/on-key-down-shared [:board.editor.plugin/plugin "a"]
  ;; Select all grows the selection: the block, then the whole text.
  [_ {:keys [vk editor-id selection select-caret! scroll!]} ^js e]
  (when (and (mod? e) (not (.-shiftKey e)) selection)
    (let [[anchor focus] selection]
      (.preventDefault e)
      (flow/dispatch :editor.core.state.hover/set-hover-block-id (first focus))
      (flow/dispatch :editor.core.state.hover/set-hover-block-id (first focus))
      (flow/dispatch-sync :editor.core.state.undo/reg-checkpoint vk editor-id)
      (flow/dispatch-sync :editor.selection.move/grow-selection vk editor-id anchor focus)
      (select-caret!)
      (scroll!)
      true)))

(defn- toggle-list
  "Shift + the shortcut turns the selected blocks into list items of `tag`,
  or back into paragraphs when one of them is one already. Original: fFd."
  [tag {:keys [vk editor-id selection scroll! caret-after!]} ^js e]
  (when (and (mod? e) (.-shiftKey e) selection)
    (.preventDefault e)
    (let [[anchor focus] selection
          o (input/object @flow/app-db vk editor-id)
          has? (some #(= tag (get-in o [:data :content % :tag])) (upd/selected-block-ids o anchor focus))]
      (flow/dispatch :editor.core.state.hover/set-hover-block-id (first focus))
      (flow/dispatch :editor.core.state.hover/set-hover-block-id (first focus))
      (flow/dispatch :editor.core.state.hover/set-hover-block-id (first focus))
      (flow/dispatch-sync :editor.core.state.upd/set-block-tag-across-selection vk editor-id (if has? :p tag) anchor focus)
      (caret-after!)
      (scroll!)
      true)))

(defmethod behavior/on-key-down-shared [:board.editor.plugin/plugin "7"] [_ ctx e] (toggle-list :ol ctx e))
(defmethod behavior/on-key-down-shared [:board.editor.plugin/plugin "8"] [_ ctx e] (toggle-list :ul ctx e))
(defmethod behavior/on-key-down-shared [:board.editor.plugin/plugin "9"] [_ ctx e] (toggle-list :checklist ctx e))
