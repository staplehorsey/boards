(ns board.mindmap.state.collapse
  "Collapsing and expanding a mind map node from its buttons on the canvas.
  Original: board.mindmap.state.collapse (Jnf collapse-children, qof
  expand-children; main.js:270940-271000).
  TODO(port): collapsing also leaves the selection of the nodes it hides
  (V_c)."
  (:require [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.undo.state :as undo]
            [items.state]
            [uni.flow :as flow]))

(defn- update-style [db id f]
  (if-let [o (items.state/get-item db id)]
    (let [o' (update-in o [:data :style] f)]
      (if (= o o')
        db
        (-> (upd/update-object db (render/render-object o' (placeholder/render-context db (:parent-id o))))
            (undo/reg-checkpoint))))
    db))

(defn collapse-children
  "Collapses node `id`. Original: Jnf."
  [db _vk id]
  (update-style db id #(assoc % :collapsed? true)))

(defn expand-children
  "Expands node `id`. Original: qof."
  [db id]
  (update-style db id #(dissoc % :collapsed?)))

(flow/reg-event ::collapse-children collapse-children)
(flow/reg-event ::expand-children expand-children)
