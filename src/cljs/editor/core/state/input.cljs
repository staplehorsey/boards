(ns editor.core.state.input
  "Editor content changes at the focus. Original: editor.core.state.input."
  (:require [board.input.state]
            [editor.core.views.input :as views-input]
            [uni.flow :as flow]))

(defn insert-new-line-at-focus
  "Splits the focused block at the caret (Enter). Only the object being
  edited takes it: after a key that moves the input elsewhere (defmod-enter
  adding a mind map sibling) it does nothing. Original: Qad."
  ([db _vk _object-id] db)
  ([db vk object-id anchor focus new-id]
   (if (or (:page? vk) (= object-id (flow/sub db :board.input.state/input-object-id)))
     (views-input/insert-paragraph! db vk object-id anchor focus new-id)
     db)))

(flow/reg-event ::insert-new-line-at-focus insert-new-line-at-focus)
