(ns board.mindmap.views.interactions
  "Keyboard actions on mind map nodes. Original: board.mindmap.views.interactions
  (delete-node Y0g, main.js:313905).
  Arrows move between nodes (move-to-side X0g).
  TODO(port): shift-tab to the parent,
  alt-enter (add a parent), duplicating nodes and re-laying out (shift-f12)."
  (:require [board.mindmap.state :as state]
            [board.object.state.del :as del]
            [board.undo.state :as undo]
            [uni.flow :as flow]))

(defn delete-node
  "Deletes node `id` with its subtree and selects the closest node.
  Original: Y0g."
  [db vk id]
  (if-let [o (get-in db [:items (:file-id vk) :woc :items id])]
    (-> (del/delete-object db o)
        (state/select-closest-node vk o)
        (undo/reg-checkpoint :operation :undo/delete :selected-object-ids #{id}))
    db))

(flow/reg-event ::delete-node delete-node)

(defn move-to-side
  "An arrow on the selected node `o`. Original: X0g."
  [db vk o side]
  (state/move-to-side db vk o side))

(flow/reg-event ::move-to-side move-to-side)
