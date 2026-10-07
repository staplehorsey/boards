(ns board.voting.state
  "Voting: the panel that starts a session. Original: board.voting.state and
  board.voting.views (E2h, the \"board-voting-views-start\" panel).
  Sessions are kept by our server (voting.start, voting.get, voting.vote,
  voting.end; docs/SERVER.md, Voting): the original's Start voting button
  makes no request without a server, so locally the button does nothing
  and the panel stays. With a server it starts a session on the board;
  everyone with edit access votes on objects (the bubbles of l1g, and the
  bar's Vote and Take back buttons for the selected object), sees only their own
  votes until the session ends, and then the results.
  Hovering an object shows its bubble while a session runs, and clicking it
  votes (board.voting.session)."
  (:require [app.api :as api]
            [app.snackbar.state]
            [board.viewport.state]
            [board.state.access]
            [local.sync-views :as sync-views]
            [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :voting [k]
  {:key k :type :voting :icon :thumbs-up-20 :tooltip "Voting" :always-available? true})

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
(flow/reg-sub ::in-progress?
              ;; Whether a session is running on the board. Original: :board.voting.state/in-progress?.
              (fn [session _file-id] (boolean (:running? session)))
              (fn [file-id] [::session file-id]))

(flow/reg-event ::set-votes-per-person (fn [db n] (assoc-in db [::root :votes-per-person] n)))

;; ---------------------------------------------------------------------------
;; The board's session (the running one, else the last that ended)

(flow/reg-sub ::session (fn [db file-id] (get-in db [::sessions file-id])))
(flow/reg-sub ::dismissed? (fn [db file-id] (= (get-in db [::dismissed file-id]) (:session-id (get-in db [::sessions file-id])))))

(defn- active-file-id [db] (:file-id (flow/sub db :board.viewport.state/backup-file-viewport-key)))

(defn- call!
  "Calls voting action `action` for the board; the answer is the session."
  [file-id action params]
  (-> (api/call! action (assoc params :board-id file-id))
      (.then #(flow/dispatch ::session-loaded file-id %))
      (.catch (fn [e]
                (flow/dispatch :app.snackbar.state/show-error
                               {:title (or (some-> e :body :message) "Voting failed")})
                (flow/dispatch ::load-session file-id)))))

(defn session-loaded [db file-id session]
  (assoc-in db [::sessions file-id] (when (map? session) session)))

(flow/reg-event ::session-loaded session-loaded)

(defn load-session
  "Reads the board's session from the server. Nothing without one."
  [db file-id]
  (when (api/server-mode?)
    (-> (api/call! "voting.get" {:board-id file-id})
        (.then #(flow/dispatch ::session-loaded file-id %))
        (.catch (fn [_] nil))))
  db)

(flow/reg-event ::load-session load-session)

(defn session-changed
  "The server says a session started or ended on `board-id`."
  [db board-id]
  (load-session db board-id))

(flow/reg-event ::session-changed session-changed)

(defn start-voting
  "Starts a session on the open board. Original: the Start voting button; it
  needs the server."
  [db]
  (let [file-id (active-file-id db)]
    (when (and (api/server-mode?) file-id)
      (call! file-id "voting.start" (when-let [n (flow/sub db ::votes-per-person)] {:votes-per-person n})))
    ;; The local editions (not parity runs): voting needs a server (local.sync-views).
    (when (and (not (api/server-mode?)) file-id (sync-views/enabled?))
      (sync-views/prompt! :voting file-id))
    (if (and (api/server-mode?) file-id) (close-start-panel db) db)))

(flow/reg-event ::start-voting start-voting)

(defn vote
  "Puts a vote (`delta` 1) on object `object-id`, or takes one back (-1)."
  [db file-id object-id delta]
  (call! file-id "voting.vote" {:object-id object-id :delta delta})
  db)

(flow/reg-event ::vote vote)

(flow/reg-event ::end-voting (fn [db file-id] (call! file-id "voting.end" {}) db))

(flow/reg-event ::dismiss (fn [db file-id]
                            (assoc-in db [::dismissed file-id] (:session-id (get-in db [::sessions file-id])))))
