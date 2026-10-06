(ns board.plan.editor
  "The editor plugins of the plan objects. Enter on a note or a card (that
  has text) adds another beside it (below, or to its right with shift), or
  at the top of its stack, and opens it for its title; mod-Enter on a note
  expands it, on a card visits it. The attachment's and the stack's plugins
  have no key behaviour of their own. Original: the \"enter\" methods of
  board.plan.note.state/plugin ($im, main.js:495444) and
  board.plan.task.state/plugin (Mwl, main.js:495274)."
  (:require [board.editor.plugins :as editor-plugins]
            [board.plan.note.object :as note-object]
            [board.plan.note.state :as note]
            [board.plan.stack.state :as stack]
            [board.plan.task.object :as task-object]
            [board.plan.task.state :as task]
            [board.text.layout :as layout]
            [clojure.string :as str]
            [editor.core.views.input :as input]
            [editor.plugin.behavior :as behavior]
            [uni.flow :as flow]))

(def note-plugin {:id :board.plan.note.state/plugin})
(def task-plugin {:id :board.plan.task.state/plugin})
(def stack-plugin {:id :board.plan.stack.state/plugin})
(def attachment-plugin {:id (keyword "board.attachment.state" "plugin")})

(defmethod editor-plugins/make-object-type-plugin :note [_] note-plugin)
(defmethod editor-plugins/make-object-type-plugin :task [_] task-plugin)
(defmethod editor-plugins/make-object-type-plugin :stack [_] stack-plugin)
(defmethod editor-plugins/make-object-type-plugin :attachment [_] attachment-plugin)

(defn- mod? [^js e] (or (.-metaKey e) (.-ctrlKey e)))

(defn- direction [^js e] (if (.-shiftKey e) :right :bottom))

(defn- blank-text?
  "Whether the editor's object has no text."
  [object]
  (every? (comp str/blank? layout/block-text val) (get-in object [:data :content])))

(defmethod behavior/on-key-down-shared [:board.plan.note.state/plugin "enter"]
  [_ {:keys [vk editor-id]} ^js e]
  (.preventDefault e)
  (let [db @flow/app-db
        object (input/object db vk editor-id)
        stack-id (when (note-object/in-stack? object) (get-in object [:data :parent-object-id]))]
    (cond
      (mod? e) (flow/dispatch ::note/open-note-modal vk editor-id)
      (blank-text? object) nil
      stack-id (flow/dispatch ::stack/add-note-to-stack vk stack-id)
      :else (flow/dispatch ::note/add-note-from vk object (direction e))))
  true)

(defmethod behavior/on-key-down-shared [:board.plan.task.state/plugin "enter"]
  [_ {:keys [vk editor-id]} ^js e]
  (.preventDefault e)
  (let [db @flow/app-db
        object (input/object db vk editor-id)
        stack-id (when (task-object/in-stack? object) (get-in object [:data :parent-object-id]))]
    (cond
      (mod? e) (flow/dispatch ::task/visit-task-object vk editor-id)
      (blank-text? object) nil
      stack-id (flow/dispatch ::stack/add-note-to-stack vk stack-id)
      :else (flow/dispatch ::task/add-card-beside vk editor-id (direction e))))
  true)
