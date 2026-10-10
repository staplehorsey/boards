(ns board.history.hide
  "What history mode hides. Original: the cs registrations of
  :board.history.state/hide-in-history-mode (main.js:470397): the toolbar (of
  the active pane), the grid and the other people's cursors; the pane only
  pans (board.viewport.pan.state). In a namespace of their own, as the
  subscriptions they feed are below board.history.state."
  (:require [app.pane.layout.state]
            [board.grid.state]
            [board.history.state :as history]
            [board.multiplayer.api]
            [board.toolbar.api]
            [uni.flow :as flow]))

(flow/reg-multi-sub-input :board.toolbar.api/force-hide-toolbar? ::history/hide-in-history-mode
                          (fn [_vk] [::history/history-mode? [:app.pane.layout.state/active-pane-id]]))
(flow/reg-multi-sub-input :board.grid.state/force-hide-grid? ::history/hide-in-history-mode
                          (fn [vk] [::history/history-mode? (:pane-id vk)]))
(flow/reg-multi-sub-input :board.multiplayer.api/force-hide-cursors? ::history/hide-in-history-mode
                          (fn [vk] [::history/history-mode? (:pane-id vk)]))
