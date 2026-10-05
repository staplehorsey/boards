(ns editor.selection.state
  "The caret of the board text editor. Original: editor.selection.state."
  (:require [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [uni.flow :as flow]))

(defn scroll-to-cursor
  "Pans the viewport so the caret's line (`caret-rect`, board coordinates)
  stays in view. Original: scroll-to-cursor.
  The original scrolls the editor's own scroller by a margin, with an animation; the board has none, so the viewport pans to keep the line in view."
  [db vk caret-rect]
  (let [visible (flow/sub db ::viewport/visible-canvas-rect vk)]
    (if (and visible caret-rect (not (rect/contains-rect? caret-rect visible)))
      (viewport/scroll-rect-into-view db vk caret-rect)
      db)))

(flow/reg-event ::scroll-to-cursor scroll-to-cursor)

(defn set-first-click-has-happened
  "Original: v9c."
  [db editor-id v]
  (assoc-in db [::editors editor-id :first-click?] v))

(flow/reg-event ::set-first-click-has-happened set-first-click-has-happened)
