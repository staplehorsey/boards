(ns board.canvas.pointer.handle
  "Drags on handles (connector anchors and the like) run their steps as
  actions: [f & args] applied to the db. Original: board.canvas.pointer.handle
  (DHh, EHh, HHh; main.js:308237-308265).
  start! runs a drag on a handle through the pointer runner, as the original's
  handle machine (PHh, registered as yVc) does: moves, the release, and
  Escape, which rolls the drag back and restores the selection.
  Original: board.canvas.pointer.handle (DHh, EHh, HHh, PHh; main.js:308237-308265)."
  (:require [board.canvas.pointer.views :as pointer]
            [board.selection.state :as selection]
            [board.undo.state :as undo]
            [uni.flow :as flow]))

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

(defn cancel
  "Rolls back what the drag did, runs the `action` that clears its state, and
  selects what was selected before. Original: HHh."
  [db vk handle-id action selected-ids]
  (-> (undo/rollback-pending db)
      (run-action vk handle-id action)
      (selection/set-selected-object-ids vk selected-ids)))

(flow/reg-event ::cancel cancel)

(defn start!
  "Starts a drag on a handle for the press `e`: runs the `start` action, then
  `(move dom-event)` (an action or nil) for each move, the `finish` action on
  release and the `cancel` action on Escape. Returns whether the drag took the
  pointer; no-start-checkpoint? leaves out the undo point before it starts.
  Original: PHh."
  [vk ^js e {:keys [start move finish cancel before-finish after-finish no-start-checkpoint?] :as _handle}]
  (let [handle-id (random-uuid)
        selected (flow/sub @flow/app-db :board.selection.state/selected-object-ids vk)
        registered (pointer/register-operation!
                    vk :handle e
                    {:move (fn [^js ev _]
                             (when-let [action (move ev)]
                               (flow/dispatch-sync ::run-action vk handle-id action :quiet)))
                     :finish (fn [_ _]
                              (let [context (when before-finish (before-finish))]
                                (flow/dispatch-sync ::finish vk handle-id finish nil)
                                (when after-finish (after-finish context))))
                     :cancel (fn [_ _] (flow/dispatch-sync ::cancel vk handle-id cancel selected))})]
    (when registered
      (when-not no-start-checkpoint? (flow/dispatch-sync :board.undo.state/reg-checkpoint))
      (flow/dispatch-sync ::run-action vk handle-id start))
    registered))
