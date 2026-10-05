(ns board.canvas.pointer.handle
  "Drags on handles (connector anchors and the like) run their steps as
  actions: [f & args] applied to the db. Original: board.canvas.pointer.handle
  (DHh, EHh, HHh; main.js:308237-308265).
  The original runs a handle drag through one machine (PHh, registered with
  the pointer runner as yVc) that also cleans up and restores the selection
  on cancel. The callers here keep their own window listeners, so Escape does
  not cancel their drags.
  TODO(port): that machine, once the callers (connector anchors and edges, the
  connector label) move onto board.canvas.pointer.views/register-operation!."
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
