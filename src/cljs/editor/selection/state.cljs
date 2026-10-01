(ns editor.selection.state
  "The caret of the board text editor. Original: editor.selection.state."
  (:require [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [uni.flow :as flow]))

(defn scroll-to-cursor
  "Pans the viewport so the caret's line (`caret-rect`, board coordinates)
  stays in view. Original: scroll-to-cursor.
  TODO(port): the original's margins and animation."
  [db vk caret-rect]
  (let [visible (flow/sub db ::viewport/visible-canvas-rect vk)]
    (if (and visible caret-rect (not (rect/contains-rect? caret-rect visible)))
      (viewport/scroll-rect-into-view db vk caret-rect)
      db)))

(flow/reg-event ::scroll-to-cursor scroll-to-cursor)
