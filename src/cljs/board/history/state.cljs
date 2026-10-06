(ns board.history.state
  "The board's time machine (history mode). Original: board.history.state
  (main.js:265561-265570)."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::history-mode? (fn [db pane-id] (boolean (get-in db [::history-mode pane-id]))))

;; TODO(server): entering history mode and loading revisions (board.history.state.rev,
;; whose root the original clears here; ::rev-root stands in for it).
(defn exit-history-mode [db pane-id]
  (-> db
      (update ::history-mode dissoc pane-id)
      (dissoc ::rev-root)))

(flow/reg-event ::exit-history-mode exit-history-mode)
