(ns editor.smart-delimiters.plugin
  "The smart delimiters plugin of the text editor: a delimiter typed over a
  selection wraps it, and a quote typed becomes a curly one. Original: the
  hook methods of the smart-delimiters plugin (main.js:455736-455751,
  plugin id editor.smart-delimiters.model/plugin-type)."
  (:require [editor.core.model.nodes :as nodes]
            [editor.core.state]
            [editor.core.state.undo]
            [editor.core.views.input :as input]
            [editor.plugin.hooks :as hooks]
            [editor.smart-delimiters.model :as model]
            [uni.flow :as flow]))

(defn- block-tag [o [block-id _]] (get-in o [:data :content block-id :tag]))

(def plugin
  "Original: zZd (FD of the plugin type)."
  {:id :editor.smart-delimiters.model/plugin-type})

(defmethod hooks/transform-keyboard-input :editor.smart-delimiters.model/plugin-type
  ;; A delimiter typed over a selection wraps it, the text inside them still
  ;; selected, as an undo checkpoint of its own. Original: lFd's method (x5c,
  ;; then save-initial-selection, reg-checkpoint, update-editor-content y5c,
  ;; reg-checkpoint).
  [{:keys [db text] :as state} _plugin editor-id vk anchor focus]
  (let [o (input/object db vk editor-id)
        [start end] (input/ordered o anchor focus)
        marks-start (input/marks-at-pos o start)
        marks-end (input/marks-at-pos o end)]
    (if-let [[open close] (when (and (not= start end) (= 1 (count text)))
                            (model/wrapping-pair text
                                                 (model/supports-smart-quotes? marks-start (block-tag o start))
                                                 (model/supports-smart-quotes? marks-end (block-tag o end))))]
      (let [n (count open)
            start' [(first start) (+ (second start) n)]
            end' (if (= (first end) (first start)) [(first end) (+ (second end) n)] end)
            forward? (= anchor start)]
        (assoc state
               :handled? true
               :db (-> db
                       (flow/call-event :editor.core.state.undo/save-initial-selection vk editor-id [anchor focus])
                       (flow/call-event :editor.core.state.undo/reg-checkpoint vk editor-id)
                       (flow/call-event :editor.core.state/update-editor-content vk editor-id
                                        #(-> % (input/insert-at end close marks-end) (input/insert-at start open marks-start)))
                       (flow/call-event :editor.core.state.undo/reg-checkpoint vk editor-id)
                       (input/set-caret (if forward? {:anchor start' :focus end'} {:anchor end' :focus start'})))))
      state)))

(defmethod hooks/on-insert-nodes-at-focus-hook :editor.smart-delimiters.model/plugin-type
  ;; The quote just typed turns curly by the character before it. Original:
  ;; Shd's method (w5c on the inserted text).
  [db _plugin editor-id vk text]
  (let [caret (input/caret db)]
    (if-not (and (#{"'" "\""} text) (vector? caret))
      db
      (let [[id off] caret
            o (input/object db vk editor-id)
            content (get-in o [:data :content id :content])
            [before after] (nodes/split-leaves (nodes/leaves content) off)
            leaf (peek before)
            t (:text leaf)]
        (if (and leaf (model/supports-smart-quotes? (:marks leaf) (block-tag o [id off])))
          (let [prev (if (> (count t) 1)
                       (subs t (- (count t) 2) (dec (count t)))
                       (when (> off 1) (subs (nodes/text content) (- off 2) (dec off))))
                curly (model/smart-quote prev text)
                leaf (assoc leaf :text (str (subs t 0 (dec (count t))) curly))]
            (input/save-object db vk (assoc-in o [:data :content id :content]
                                               (nodes/build (concat (pop before) [leaf] after)))))
          db)))))
