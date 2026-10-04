(ns board.canvas.pointer.handle
  "Drags on handles (connector anchors and the like) run their steps as
  actions: [f & args] applied to the db. Original: board.canvas.pointer.handle
  (DHh, EHh, HHh; main.js:308237-308265).
  TODO(port): the handle machine (yVc) with its cleanup and selection
  restoring on cancel."
  (:require [uni.flow :as flow]))

(defn run-action
  "Original: DHh."
  [db _vk _handle-id [f & args]]
  (if f (apply f db args) db))

(flow/reg-event ::run-action run-action)

(defn finish
  "Runs the last action, then `after` (an action too). Original: EHh."
  [db vk handle-id action after]
  (-> (run-action db vk handle-id action)
      (run-action vk handle-id after)))

(flow/reg-event ::finish finish)
