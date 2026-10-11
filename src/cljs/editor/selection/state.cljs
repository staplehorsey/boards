(ns editor.selection.state
  "The caret of the board text editor. Original: editor.selection.state."
  (:require [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [uni.flow :as flow]))

(defn scroll-to-cursor
  "Pans the viewport so the caret's line (`caret-rect`, board coordinates)
  stays in view. Original: scroll-to-cursor.
  The original scrolls the editor's own scroller by a margin, with an animation; the board has none, so the viewport pans to keep the line in view.
  It pans once the line comes within a margin of the view's edge (40px above, 80 below, 20 at
  the sides), not once it has left it: the line never reaches the edge half cut."
  [db vk caret-rect]
  (let [visible (flow/sub db ::viewport/visible-canvas-rect vk)
        zoom (or (flow/sub db ::viewport/zoom vk) 1)
        near (some-> caret-rect (rect/outset {:left (* zoom 20) :right (* zoom 20) :top (* zoom 40) :bottom (* zoom 80)}))]
    (if (and visible near (not (rect/contains-rect? near visible)))
      (viewport/scroll-rect-into-view db vk caret-rect)
      db)))

(flow/reg-event ::scroll-to-cursor scroll-to-cursor)

(defn set-first-click-has-happened
  "Original: v9c."
  [db editor-id v]
  (assoc-in db [::editors editor-id :first-click?] v))

(flow/reg-event ::set-first-click-has-happened set-first-click-has-happened)

(defn scroll-to
  "Asks for the editor to scroll `to` (:cursor) once it has measured. The
  request waits in the editor's state; the board has no scroller of its own
  (the viewport pans for the caret, see scroll-to-cursor). Original: ERj
  (gvd), which stores {:to … :position … :margin … :behavior …} as
  :scroll-on-measure."
  [db editor-id to & {:keys [position margin behavior]}]
  (assoc-in db [::editors editor-id :scroll-on-measure]
            {:to to :position position :margin margin :behavior behavior}))

(flow/reg-event ::scroll-to scroll-to)

(defn start-drag-select
  "The pointer went down in the editor's text: a selection is being dragged.
  Original: zQk."
  [db editor-id]
  (assoc-in db [::editors editor-id :dragging?] true))

(flow/reg-event ::start-drag-select start-drag-select)

(defn end-drag-select
  "The selection is let go of. Original: qwl."
  [db editor-id]
  (assoc-in db [::editors editor-id :dragging?] false))

(flow/reg-event ::end-drag-select end-drag-select)
