(ns editor.code-block.state
  "The syntax of code blocks: the languages the Syntax Highlighting menu lists
  and setting the syntax of the selected code blocks. Original:
  editor.code-block.syntax.state (the languages jVb, the events bHd)."
  (:require [editor.code-block.languages :as languages]
            [editor.core.state.upd :as upd]
            [editor.core.views.input :as input]
            [uni.flow :as flow]))

(def languages
  "[syntax title] of the Syntax Highlighting menu, see editor.code-block.languages."
  languages/all)

(defn title-of
  "The title of `syntax` in the menu."
  [syntax]
  (or (some (fn [[s title]] (when (= s syntax) title)) languages) "Auto"))

(defn set-syntax
  "Gives the selected code blocks of the editor `object-id` the `syntax`.
  Original: bHd."
  [db vk object-id syntax anchor focus]
  (if-let [o (input/object db vk object-id)]
    (let [o' (reduce (fn [o id] (cond-> o (= :code-block (get-in o [:data :content id :tag]))
                                        (assoc-in [:data :content id :syntax] syntax)))
                     o (upd/selected-block-ids o anchor focus))]
      (-> (input/save-object (input/before-edit db o nil) vk o')
          (assoc ::input/caret {:anchor anchor :focus focus})))
    db))

(flow/reg-event ::set-syntax set-syntax)

(defn selection-syntax
  "The syntax the selected code blocks of `o` share (:auto when they differ),
  nil when the selection has no code block."
  [o anchor focus]
  (let [syntaxes (set (keep #(let [b (get-in o [:data :content %])] (when (= :code-block (:tag b)) (:syntax b :auto)))
                            (upd/selected-block-ids o anchor focus)))]
    (when (seq syntaxes) (if (= 1 (count syntaxes)) (first syntaxes) :auto))))
