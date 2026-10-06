(ns editor.emoji.model
  "The emoji plugin of the full editor: a :shortcode: typed in the text
  becomes its emoji once the closing colon is typed. Original: the emoji
  plugin (editor.emoji.model/emoji, main.js:223961) with the shortcode
  reading of the insert-text operation (KXb)."
  (:require [common.reactions.state.emoji]
            [editor.core.model.emoji :as emoji]
            [editor.core.model.nodes :as nodes]
            [editor.core.views.input :as input]
            [editor.plugin.hooks :as hooks]
            [uni.flow :as flow]))

(def plugin {:id :editor.emoji.model/emoji})

(defmethod hooks/on-insert-nodes-at-focus-hook :editor.emoji.model/emoji
  ;; The colon just typed closes a shortcode when the text before it is
  ;; :name: of a known emoji: the shortcode is replaced by the emoji.
  [db _plugin editor-id vk text]
  (let [caret (input/caret db)]
    (if-not (and (= ":" text) (vector? caret))
      db
      (let [[id off] caret
            o (input/object db vk editor-id)
            before (subs (nodes/text (input/block-content o id)) 0 (min off (count (nodes/text (input/block-content o id)))))]
        (if-let [[whole name] (re-find #":([a-z0-9_+\-]+):$" before)]
          (if-let [native (emoji/native (flow/sub db :common.reactions.state.emoji/emojis)
                                        (flow/sub db :common.reactions.state.emoji/aliases) name)]
            (let [from (- off (count whole))
                  marks (input/marks-at-pos o [id from])
                  o' (-> (input/delete-between o [id from] [id off])
                         (input/insert-at [id from] native marks))]
              (-> (input/save-object db vk o')
                  (assoc ::input/caret [id (+ from (count native))])))
            db)
          db)))))
