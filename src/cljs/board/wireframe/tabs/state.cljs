(ns board.wireframe.tabs.state
  "The editor plugin of wireframe tabs: Tab moves to the next tab's text
  (shift-Tab to the one before), Enter adds a tab after the one being edited
  (shift-Enter breaks the line). Original: board.wireframe.tabs.state (plugin
  kzm; its tab and enter methods main.js:506626-506640)."
  (:require [board.editor.plugins :as editor-plugins]
            [board.input.state :as input]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.undo.state :as undo]
            [editor.core.views.input :as editor-input]
            [editor.plugin.behavior :as behavior]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(def plugin {:id :board.wireframe.tabs.state/plugin})

(defmethod editor-plugins/make-object-type-plugin :w-tabs [_] plugin)

(defn- tab-ids
  "The ids of the tabs' blocks of object `o` in order."
  [o]
  (mapv first (editor-input/sorted-blocks o)))

(defn move-to-tab
  "Puts the caret in the text of the tab after block `block-id` of editor
  `id` (before it with `back?`), if there is one. Original: the tab method's
  focus of the neighbouring block (fR)."
  [db vk id block-id back?]
  (let [ids (tab-ids (editor-input/object db vk id))
        i (.indexOf ids block-id)
        target (nth ids (if back? (dec i) (inc i)) nil)]
    (if (and target (>= i 0) (not (neg? (if back? (dec i) (inc i)))))
      (input/set-input-object-id db id vk :force? true :focus-block target)
      db)))

(flow/reg-event ::move-to-tab move-to-tab)

(defn add-tab-after
  "Adds an empty tab after block `block-id` and edits it. Original: the enter
  method's insert of a paragraph after the block (eO with tXb)."
  [db vk id block-id]
  (let [object (editor-input/object db vk id)
        ids (tab-ids object)
        i (.indexOf ids block-id)]
    (if (neg? i)
      db
      (let [new-id (random-uuid)
            idx (str-index/key-between (get-in object [:data :content block-id :idx])
                                       (some->> (nth ids (inc i) nil) (get-in object [:data :content]) :idx))
            object (-> (get-in db [:items (:file-id vk) :woc :items id])
                       (assoc-in [:data :content new-id] {:tag :p :idx idx :content []})
                       (render/render-object (placeholder/render-context db (:file-id vk))))]
        (-> (upd/update-object db object)
            (undo/reg-checkpoint :operation :undo/add-option)
            (input/set-input-object-id id vk :force? true :focus-block new-id))))))

(flow/reg-event ::add-tab-after add-tab-after)

(defmethod behavior/on-key-down-shared [:board.wireframe.tabs.state/plugin "tab"]
  [_ {:keys [vk editor-id selection]} ^js e]
  (.preventDefault e)
  (when-let [[_ [block-id _]] selection]
    (flow/dispatch ::move-to-tab vk editor-id block-id (.-shiftKey e)))
  true)

(defmethod behavior/on-key-down-shared [:board.wireframe.tabs.state/plugin "enter"]
  [_ {:keys [vk editor-id selection]} ^js e]
  (when-not (.-shiftKey e)
    (.preventDefault e)
    (when-let [[_ [block-id _]] selection]
      (flow/dispatch ::add-tab-after vk editor-id block-id))
    true))
