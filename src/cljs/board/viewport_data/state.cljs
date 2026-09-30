(ns board.viewport-data.state
  "Per-viewport state of a board, stored in the board's working copy:
  [:items file-id :woc :viewports viewport-id]."
  (:require [items.state]
            [uni.flow :as flow]))

(defn viewport-path [{:keys [file-id viewport-id]}] [:items file-id :woc :viewports viewport-id])

(defn update-viewport
  "Applies (f data & args) to the viewport data of viewport key `vk`."
  [db vk f & args]
  (update-in db (viewport-path vk) #(apply f % args)))

(flow/reg-sub ::viewports :viewports (fn [file-id] [:items.state/parent-woc file-id]))
(flow/reg-sub ::viewport-keys (fn [viewports _] (keys viewports)) (fn [file-id] [::viewports file-id]))
(flow/reg-sub ::viewport-data (fn [viewports {:keys [viewport-id]}] (get viewports viewport-id))
              (fn [{:keys [file-id]}] [::viewports file-id]))
