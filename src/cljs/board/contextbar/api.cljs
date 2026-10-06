(ns board.contextbar.api
  "Whether the context bar (style controls for the selection) shows.
  Original: b0h."
  (:require [board.image.crop.editing]
            [board.history.state]
            [board.selection.state]
            [items.state.access]
            [uni.flow :as flow]))

(flow/reg-sub ::show-contextbar?
              (fn [{:keys [rw? selection? history-mode? cropping?]} _] (and rw? selection? (not history-mode?) (not cropping?)))
              (fn [{:keys [file-id pane-id] :as vk}]
                {:rw? [:items.state.access/can-write-content? file-id]
                 :selection? [:board.selection.state/anything-selected? vk]
                 :history-mode? [:board.history.state/history-mode? pane-id]
                 :cropping? [:board.image.crop.editing/editing-image? vk]}))
