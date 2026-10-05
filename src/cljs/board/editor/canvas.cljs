(ns board.editor.canvas
  "Text drawn on the canvas reacting to the pointer. Original:
  board.editor.canvas."
  (:require [board.canvas.state]
            [uni.flow :as flow]))

(flow/reg-sub ::object-hover-id
              ;; The id of the text element (a link, a checkbox) the pointer is
              ;; over in object `id`, from the hitbox the mouse entered.
              ;; Original: cPf.
              (fn [context _vk id]
                (when (= id (:item-id context))
                  (get-in context [:hitbox :element :id])))
              (fn [vk _id] [:board.canvas.state/mouse-enter-context vk]))
