(ns editor.a11y.views
  "The doc's live region: a screen reader hears the block the caret is in as it
  moves (\"Heading 1, Plan\", \"2. two\"). Visually hidden. Original:
  editor.a11y.plugin (the region of the plugin's view, polite, atomic off)."
  (:require [editor.a11y.model :as model]
            [editor.core.views.input :as input]
            [uni.flow :as flow :refer [<sub]]))

(flow/reg-sub ::announcement
              ;; What to say for the caret of the doc's editor `vk`, if it is in the doc `page-id`.
              (fn [db vk page-id]
                (let [caret (::input/caret db)
                      block-id (when (vector? caret) (first caret))
                      o (when block-id (input/object db vk page-id))
                      blocks (when o (input/sorted-blocks o))
                      i (when blocks (input/block-index blocks block-id))]
                  (when i
                    (model/describe (mapv (fn [[_ b]] (update b :content #(or % []))) blocks) i)))))

(defn region
  "The hidden region of the doc editor `vk`."
  [vk page-id]
  [:div {:data-wc "screen-reader-region" :role "region" :aria-live "polite" :aria-atomic false
         :style {:position :absolute :width "1px" :height "1px" :margin "-1px" :padding 0 :overflow :hidden
                 :clip "rect(0,0,0,0)" :white-space :nowrap :border 0}}
   (<sub ::announcement vk page-id)])
