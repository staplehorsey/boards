(ns board.debug.state
  "Debugging aids drawn over the board: things to highlight (rects, points,
  paths), drawn by board.debug.views.overlay. Nothing in the app turns them
  on; they are for a developer's console, as in the original.
  Original: board.debug.state.search (r4h, d4h/e4h: T$g, U$g; main.js:317831,
  318043-318076).
  The chunk highlighting is board.debug.state.search; the admin's commands that
  turn it on are in board.views.cmd.
  TODO(port): the debug sidebar's other tabs (board.debug.views.sidebar: snapping,
  health, fake movements and cursors, objects, settings)."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::highlighted-things
              ;; [[type data & opts] …]: type :rect {:x :y :width :height}, :pos {:x :y} or :path
              ;; (a geom.paper path, with :show-points?). Original: T$g.
              (fn [db _] (get-in db [::root :highlighted-things])))

(defn set-highlighted-things
  "Original: U$g."
  [db things]
  (assoc-in db [::root :highlighted-things] things))

(flow/reg-event ::set-highlighted-things set-highlighted-things)
