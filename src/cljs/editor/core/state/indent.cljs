(ns editor.core.state.indent
  "Indenting the selected blocks (Tab, shift-Tab in the editor). Original:
  editor.core.state.indent (indent-selection fJd, dedent-selection gJd, with
  editor.core.model.upd's indent-block and dedent-block)."
  (:require [editor.core.views.input :as input]
            [uni.flow :as flow]))

(defmulti max-indent-level
  "How deep blocks of an object can be indented. Original: the
  :max-indent-level of the editor config (ay; 8 unless the object type's
  config sets it: 2 for sticky notes)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod max-indent-level :default [_] 8)
(defmethod max-indent-level :simple-note [_] 2)

(defn- selected-block-ids [o anchor focus]
  (let [[[sid] [eid]] (input/ordered o anchor focus)
        blocks (input/sorted-blocks o)
        i (input/block-index blocks sid)
        j (input/block-index blocks eid)]
    (map first (subvec blocks i (inc j)))))

(defn- shift-indent
  "Each selected block `delta` levels deeper, between 0 and the object's
  deepest level. Original: Uxb."
  [db vk object-id anchor focus delta]
  (if-let [o (input/object db vk object-id)]
    (let [deepest (max-indent-level o)
          o (reduce (fn [o id]
                      (update-in o [:data :content id]
                                 #(assoc % :indent (-> (+ (:indent % 0) delta) (max 0) (min deepest)))))
                    o (selected-block-ids o anchor focus))]
      (-> (input/save-object (input/before-edit db (input/object db vk object-id) nil) vk o)
          (assoc ::input/caret (if (= anchor focus) anchor {:anchor anchor :focus focus}))))
    db))

(defn indent-selection
  "Original: fJd."
  [db vk object-id anchor focus]
  (shift-indent db vk object-id anchor focus 1))

(flow/reg-event ::indent-selection indent-selection)

(defn dedent-selection
  "Original: gJd."
  [db vk object-id anchor focus]
  (shift-indent db vk object-id anchor focus -1))

(flow/reg-event ::dedent-selection dedent-selection)
