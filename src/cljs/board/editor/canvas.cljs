(ns board.editor.canvas
  "Text elements of objects drawn on the canvas: which element (a link, a
  reference) the pointer is over. Original: board.editor.canvas
  (main.js:477386-477430)."
  (:require [board.canvas.state :as canvas]
            [geom.rect :as rect]
            [uni.flow :as flow]))

(flow/reg-sub ::object-hover-id
              ;; Original: cPf, the id of the hovered hitbox's element when it is
              ;; one of object `item-id`'s.
              (fn [context _vk item-id]
                (when (= item-id (:item-id context))
                  (get-in context [:hitbox :element :id])))
              (fn [vk _item-id] [::canvas/mouse-enter-context vk]))

(defn hitbox-collision
  "The first of the object's hitboxes (a checklist box, a link, …) under
  board point `pos`. Original: board.editor.gfx.extra-data/hitbox-collision
  (dPf)."
  [object pos]
  (some #(when (rect/contains-point? (:box %) pos) %) (get-in object [:data :hitboxes])))

(defmulti cursor
  "The pointer's cursor over a hitbox, by its element's tag. Original:
  board.editor.canvas/cursor (iPf)."
  (fn [hitbox _vk _object _pos] (get-in hitbox [:element :tag])))
(defmethod cursor :default [_ _ _ _] :pointer)

(defn object-cursor
  "The cursor over the hitbox of `object` under `pos`, if any. Original: jPf."
  [vk object pos]
  (some-> (hitbox-collision object pos) (cursor vk object pos)))
