(ns board.contextbar.api
  "Whether the context bar (style controls for the selection) shows."
  (:require [items.state.access]
            [uni.flow :as flow]))

;; TODO(port): selection (board.selection.state) and history mode
;; (board.history.state) are not ported yet; there is no selection locally
;; until they are.
(flow/reg-sub ::show-contextbar?
              (fn [{:keys [rw? selection? history-mode?]} _] (and rw? selection? (not history-mode?)))
              (fn [{:keys [file-id]}] {:rw? [:items.state.access/can-write-content? file-id] :selection? false :history-mode? false}))
