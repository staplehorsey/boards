(ns common.table.pointer.state
  "Where the pointer is while a table is selected, in page coordinates: the
  window's pointer moves are reported (board.table.views mounts the tracker),
  and the plus on the line between two grips shows while the pointer is
  near it. Original: common.table.pointer.state (set-pointer-page-pos,
  pointer-page-pos, pointer-near-col-insert-buttons?,
  pointer-near-row-insert-buttons?; main.js:327974, 335745).
  The original's drop target of a grip being dragged also reads it."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::pointer-page-pos (fn [db] (::pos db)))

(defn set-pointer-page-pos
  "The pointer is at page point `pos` ({:x :y})."
  [db pos]
  (assoc db ::pos pos))

(flow/reg-event ::set-pointer-page-pos set-pointer-page-pos)
