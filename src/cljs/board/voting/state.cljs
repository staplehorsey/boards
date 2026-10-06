(ns board.voting.state
  "Voting: the panel that starts a session. Original: board.voting.state and
  board.voting.views (E2h, the \"board-voting-views-start\" panel).
  TODO(server): starting a session. In the reference the Start voting button
  does nothing without the server (no request is made and the panel stays);
  sessions (:voting-session), their participants and votes, the vote bubbles
  on objects (l1g), the running session's controls and its results all need
  the server."
  (:require [board.tool.state :as tool]
            [uni.flow :as flow]))

(def counts "The choices of votes per person; nil is unlimited." [1 2 3 4 5 6 7 8 9 nil])

(flow/reg-sub ::root ::root)
(flow/reg-sub ::start-panel-open? (fn [root] (boolean (:start-panel-open? root))) [::root])
(flow/reg-sub ::votes-per-person (fn [root] (if (contains? root :votes-per-person) (:votes-per-person root) 5)) [::root])

(defn open-start-panel
  "Opens the panel; the All tools menu closes."
  [db]
  (-> (tool/unset-pri-tool db) (assoc-in [::root :start-panel-open?] true)))
(defn close-start-panel [db] (assoc-in db [::root :start-panel-open?] false))

(flow/reg-event ::open-start-panel open-start-panel)
(flow/reg-event ::close-start-panel close-start-panel)
(flow/reg-event ::set-votes-per-person (fn [db n] (assoc-in db [::root :votes-per-person] n)))

;; Start voting needs the server; see the namespace docstring.
(flow/reg-event ::start-voting (fn [db] db))
