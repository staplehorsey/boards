(ns board.editor.canvas
  "Text elements of objects drawn on the canvas: which element (a link, a
  reference) the pointer is over. Original: board.editor.canvas
  (main.js:477386-477430)."
  (:require [board.canvas.state :as canvas]
            [uni.flow :as flow]))

(flow/reg-sub ::object-hover-id
              ;; Original: cPf, the id of the hovered hitbox's element when it is
              ;; one of object `item-id`'s.
              (fn [context _vk item-id]
                (when (= item-id (:item-id context))
                  (get-in context [:hitbox :element :id])))
              (fn [vk _item-id] [::canvas/mouse-enter-context vk]))
