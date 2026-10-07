(ns board.debug.state
  "Debugging aids drawn over the board: things to highlight (rects, points,
  paths) and drawings other code registers, both shown by
  board.debug.views.overlay. Nothing in the app turns them on; they are for
  a developer's console, as in the original. Original: board.debug.state.search
  (r4h, d4h/e4h: T$g, U$g) and the registry Dah of board.debug.views.overlay
  (main.js:317831, 318043-318076, 493374).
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

(defonce ^{:doc "Drawings other code adds to the overlay: id -> (fn [vk]) returning svg hiccup in board coordinates. Original: Dah."}
  elements (atom {}))

(defn add-element! [id f] (swap! elements assoc id f))
(defn remove-element! [id] (swap! elements dissoc id))
