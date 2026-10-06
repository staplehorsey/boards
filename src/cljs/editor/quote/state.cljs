(ns editor.quote.state
  "Quoting the selected blocks of a doc. Original: editor.quote.state."
  (:require [editor.core.state.upd :as upd]
            [editor.core.views.input :as input]
            [uni.flow :as flow]))

(defn update-selection-quote-level
  "The selected blocks are quoted `level` deep (0: not quoted).
  Original: update-selection-quote-level."
  [db vk object-id level anchor focus]
  (if-let [o (input/object db vk object-id)]
    (let [o' (reduce (fn [o id]
                       (update-in o [:data :content id]
                                  #(if (pos? level) (assoc % :quote-level level) (dissoc % :quote-level))))
                     o (upd/selected-block-ids o anchor focus))]
      (-> (input/save-object (input/before-edit db o nil) vk o')
          (assoc ::input/caret {:anchor anchor :focus focus})))
    db))

(flow/reg-event ::update-selection-quote-level update-selection-quote-level)
