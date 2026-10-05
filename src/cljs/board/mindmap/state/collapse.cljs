(ns board.mindmap.state.collapse
  "Collapsing and expanding a mind map node from its buttons on the canvas.
  Original: board.mindmap.state.collapse (Jnf collapse-children, qof
  expand-children; main.js:270940-271000)."
  (:require [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.state :as selection]
            [board.undo.state :as undo]
            [items.state]
            [uni.flow :as flow]))

(defn- update-style [db id f & [before-checkpoint]]
  (if-let [o (items.state/get-item db id)]
    (let [o' (update-in o [:data :style] f)]
      (if (= o o')
        db
        (-> (upd/update-object db (render/render-object o' (placeholder/render-context db (:parent-id o))))
            ((or before-checkpoint identity))
            (undo/reg-checkpoint))))
    db))

(defn- descendant-ids
  "The ids of the nodes under node `id`. Original: XDc (YDc without it)."
  [db id]
  (let [items (vals (get-in db [:items (:parent-id (items.state/get-item db id)) :woc :items]))
        kids (fn [pid] (keep #(when (and (= pid (get-in % [:data :parent-object-id])) (not (:deleted %))) (:item-id %)) items))]
    (loop [todo (vec (kids id)) out #{}]
      (if-let [k (peek todo)]
        (recur (into (pop todo) (remove out (kids k))) (conj out k))
        out))))

(defn collapse-children
  "Collapses node `id` (one with children), leaving the selection of the
  nodes it hides. Original: Jnf (QDc, V_c, YDc)."
  [db vk id]
  (let [hidden (descendant-ids db id)]
    (if (seq hidden)
      (update-style db id #(assoc % :collapsed? true) #(selection/unselect-object-ids % vk hidden))
      db)))

(defn expand-children
  "Expands node `id`. Original: qof."
  [db id]
  (update-style db id #(dissoc % :collapsed?)))

(flow/reg-event ::collapse-children collapse-children)
(flow/reg-event ::expand-children expand-children)
