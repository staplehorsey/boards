(ns board.debug.state
  "Debugging aids drawn over the board: things to highlight (rects, points,
  paths), drawn by board.debug.views.overlay, and the snapping guides the
  debug sidebar's Viewport section can show there (all the alignment lines,
  all the spacing marks). The highlighting is for a developer's console, as in
  the original; the sidebar itself is board.debug.views.sidebar, with its tabs
  (objects, settings, move, multiplayer: board.debug.views.sidebar.*), the
  health check (board.debug.state.health) and the fake movements and pointers
  (board.debug.state.fake).
  Original: board.debug.state.search (r4h, d4h/e4h: T$g, U$g; main.js:317831,
  318043-318076); the snapping toggles are wph and xph (main.js:496394).
  The chunk highlighting is board.debug.state.search; the admin's commands that
  turn it on are in board.views.cmd."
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

;; Showing every snap point of the objects around a move, beyond the guides of the move itself:
;; the alignment lines (wph) and the spacing marks (xph).
(flow/reg-sub ::snapping-alignment? (fn [db _] (boolean (get-in db [::root :snapping-alignment?]))))
(flow/reg-sub ::snapping-spacing? (fn [db _] (boolean (get-in db [::root :snapping-spacing?]))))
(flow/reg-event ::set-snapping-alignment (fn [db on?] (assoc-in db [::root :snapping-alignment?] (boolean on?))))
(flow/reg-event ::set-snapping-spacing (fn [db on?] (assoc-in db [::root :snapping-spacing?] (boolean on?))))
