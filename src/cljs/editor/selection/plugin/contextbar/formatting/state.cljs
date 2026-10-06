(ns editor.selection.plugin.contextbar.formatting.state
  "What the doc page's selection bar does to the selected blocks: puts them
  in a callout or not. Original: the
  selection-contextbar-formatting plugin's controls."
  (:require [editor.core.state.upd :as upd]
            [editor.core.views.input :as input]
            [uni.flow :as flow]))

(def block-kinds
  "The kinds of the bar's block type menu (the slash menu's block types)."
  [:p :h1 :h2 :h3 :ul :ol :checklist :code-block :togglelist])

(defn- update-selected
  "Object `object-id` with `f` applied to each selected block, saved as one
  edit, the selection kept."
  [db vk object-id anchor focus f]
  (if-let [o (input/object db vk object-id)]
    (let [o' (reduce (fn [o id] (update-in o [:data :content id] f))
                     o (upd/selected-block-ids o anchor focus))]
      (-> (input/save-object (input/before-edit db o nil) vk o')
          (assoc ::input/caret {:anchor anchor :focus focus})))
    db))

(defn set-callout
  "The selected blocks are in a callout, or not."
  [db vk object-id callout? anchor focus]
  (update-selected db vk object-id anchor focus
                   #(if callout? (assoc % :callout-level 1) (dissoc % :callout-level))))

(flow/reg-event ::set-callout set-callout)

(defn selection-blocks
  "The selected blocks of the object [id block] in order."
  [o anchor focus]
  (map (fn [id] (get-in o [:data :content id])) (upd/selected-block-ids o anchor focus)))
