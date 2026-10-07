(ns ai.chat.state
  "The AI chat sidebar: the agent panel that opens with defmod-. (the command
  Agent). Original: ai.chat.state (open?, fullscreen?, sidebar-width,
  current-sidebar-width, resizing?, messages, in-turn messages, submit,
  starter prompts; main.js:296380-299200, 485658-487110).
  The original runs its agent in the browser against a hosted model service;
  here the server runs it (docs/SERVER.md, `ai.chat`): the page sends the
  conversation and the board that is open, and gets the agent's answer with
  the tool calls it made on the way (they edit boards as the user, so the
  edits come back through live sync). The chat is kept in this browser per
  workspace. With no ANTHROPIC_API_KEY on the server (`ai?` false) the chat
  is not available: no command, no panel, no width."
  (:require [account.state.user]
            [app.api :as api]
            [app.pane.layout.state]
            [clojure.string :as str]
            [uni.flow :as flow]
            [workspace.state.get]))

(def default-width "Original: the sidebar's default width." 400)
(def min-width 320)

(defn- storage-get [k] (try (js/localStorage.getItem k) (catch :default _ nil)))
(defn- storage-set! [k v] (try (js/localStorage.setItem k v) (catch :default _ nil)))

(defn- workspace-id [db] (flow/sub db :workspace.state.get/active-workspace-id))

(defn- chat-key [db] (str "boards.ai-chat." (workspace-id db)))

(defn- save!
  "Keeps the chat of the open workspace in this browser."
  [db]
  (let [{:keys [messages starter-dismissed?]} (::root db)]
    (storage-set! (chat-key db)
                  (js/JSON.stringify
                   (clj->js {:messages (mapv #(select-keys % [:role :text :tool-calls :error?]) (take-last 60 messages))
                             :starter-dismissed? (boolean starter-dismissed?)})))))

(defn load-chat
  "Reads the saved chat of the open workspace."
  [db]
  (let [saved (some-> (storage-get (chat-key db)) (#(try (js/JSON.parse %) (catch :default _ nil))))
        data (when saved (js->clj saved :keywordize-keys true))]
    (update db ::root assoc
            :messages (mapv #(-> % (update :role keyword)) (:messages data))
            :starter-dismissed? (boolean (:starter-dismissed? data)))))

(flow/reg-event ::load-chat load-chat)

;; ---------------------------------------------------------------------------
;; What the panel shows

(flow/reg-sub ::root (fn [db] (::root db)))

;; Sending a message with ⌘/Ctrl+Enter (Enter makes a new line) instead of
;; Enter (Shift+Enter makes a new line): a preference. Original: QMe, RMe, SMe.
(def ^:private submit-path [:ai-chat :submit-with-defmod-enter?])
(flow/reg-sub ::submit-with-defmod-enter? (fn [user] (boolean (get-in user (into [:data] submit-path)))) [:account.state.user/user])
(flow/reg-event ::set-submit-with-defmod-enter
                (fn [db on?] (account.state.user/update-user-data db submit-path on?)))

;; Whether this server has an agent: the user's ai? flag. Original: ai.chat.state/available?.
(flow/reg-sub ::available?
              (fn [db] (boolean (and (api/server-mode?) (get-in db [:user :ai?])
                                     (not (flow/sub db :workspace.state.get/guest?))
                                     (flow/sub db :workspace.state.get/editor?)))))

(flow/reg-sub ::open? (fn [root] (boolean (:open? root))) [::root])
(flow/reg-sub ::fullscreen? (fn [root] (boolean (:fullscreen? root))) [::root])
(flow/reg-sub ::resizing? (fn [root] (boolean (:resizing? root))) [::root])
(flow/reg-sub ::sidebar-width (fn [root] (or (:sidebar-width root) default-width)) [::root])
(flow/reg-sub ::messages (fn [root] (:messages root)) [::root])
(flow/reg-sub ::in-turn? (fn [root] (boolean (:in-turn? root))) [::root])
(flow/reg-sub ::starter-prompts-dismissed? (fn [root] (boolean (:starter-dismissed? root))) [::root])
(flow/reg-sub ::show-empty-state? (fn [root] (empty? (:messages root))) [::root])
(flow/reg-sub ::show-starter-prompts?
              (fn [{:keys [empty? dismissed?]}] (and empty? (not dismissed?)))
              {:empty? [::show-empty-state?] :dismissed? [::starter-prompts-dismissed?]})

;; The room the open panel takes from the page. Original: current-sidebar-width.
(flow/reg-sub ::current-sidebar-width
              (fn [{:keys [available? open? fullscreen? sidebar-width]}]
                (if (and available? open? (not fullscreen?)) sidebar-width 0))
              {:available? [::available?] :open? [::open?] :fullscreen? [::fullscreen?] :sidebar-width [::sidebar-width]})

(flow/reg-sub ::title
              ;; The chat's name: its first question, or "New chat". Original: the chat item's title.
              (fn [messages]
                (if-let [first-question (some #(when (= :user (:role %)) (:text %)) messages)]
                  (let [one-line (str/replace first-question #"\s+" " ")]
                    (if (> (count one-line) 40) (str (subs one-line 0 39) "…") one-line))
                  "New chat"))
              [::messages])

(flow/reg-sub ::can-submit?
              (fn [{:keys [in-turn? available?]}] (and available? (not in-turn?)))
              {:in-turn? [::in-turn?] :available? [::available?]})

(def starter-prompts
  "What the empty chat offers to ask. Original: the starter prompts (ai.chat.state/show-starter-prompts?)."
  ["Summarize this board"
   "Add sticky notes with ideas for this board"
   "Organize the notes on this board into groups"
   "Make a mind map about …"])

;; ---------------------------------------------------------------------------
;; Opening, sizing

(defn set-open
  "Opens or closes the panel. Original: set-open."
  [db open?]
  (assoc-in db [::root :open?] (boolean open?)))

(flow/reg-event ::set-open set-open)

(defn toggle-open
  "The command Agent (defmod-.) and the panel's close button. Original: toggle-open."
  [db]
  (if (flow/sub db ::available?)
    (set-open db (not (flow/sub db ::open?)))
    db))

(flow/reg-event ::toggle-open toggle-open)

(defn set-fullscreen [db fullscreen?] (assoc-in db [::root :fullscreen?] (boolean fullscreen?)))
(flow/reg-event ::set-fullscreen set-fullscreen)

(defn set-resizing [db resizing?] (assoc-in db [::root :resizing?] (boolean resizing?)))
(flow/reg-event ::set-resizing set-resizing)

(defn set-sidebar-width
  "The panel's width, at least `min-width` and at most half the window."
  [db width]
  (let [window (or (some-> js/window .-innerWidth) 1200)]
    (assoc-in db [::root :sidebar-width] (js/Math.round (max min-width (min width (max min-width (/ window 2))))))))

(flow/reg-event ::set-sidebar-width set-sidebar-width)

(defn reset-sidebar-width [db] (update db ::root dissoc :sidebar-width))
(flow/reg-event ::reset-sidebar-width reset-sidebar-width)

;; ---------------------------------------------------------------------------
;; The conversation

(defn dismiss-starter-prompts [db] (-> (assoc-in db [::root :starter-dismissed?] true) (doto save!)))
(defn undismiss-starter-prompts [db] (-> (assoc-in db [::root :starter-dismissed?] false) (doto save!)))
(flow/reg-event ::dismiss-starter-prompts dismiss-starter-prompts)
(flow/reg-event ::undismiss-starter-prompts undismiss-starter-prompts)

(defn new-chat
  "Starts again with an empty conversation. Original: new-chat."
  [db]
  (let [db (-> db (update ::root assoc :messages [] :in-turn? false :turn nil))]
    (save! db)
    db))

(flow/reg-event ::new-chat new-chat)

(defn- open-board-id
  "The board the user has open, which the agent is told about."
  [db]
  (let [item (flow/sub db :app.pane.layout.state/active-item)]
    (when (and item (= :file (:item-type item))) (:item-id item))))

(defn- wire-messages
  "The conversation as the server takes it: the turns' text."
  [messages]
  (mapv (fn [{:keys [role text]}] {:role (name role) :content text})
        (remove :error? messages)))

(defn- finish-turn
  "The agent's answer to turn `turn`, unless the user stopped or started over."
  [db turn message]
  (if (= turn (get-in db [::root :turn]))
    (let [db (-> db
                 (update-in [::root :messages] (fnil conj []) message)
                 (update ::root assoc :in-turn? false :turn nil))]
      (save! db)
      db)
    db))

(flow/reg-event ::finish-turn finish-turn)

(defn- error-text [e]
  (let [code (get-in e [:body :error])]
    (case code
      "ai-disabled" "AI isn't set up on this server."
      "ai-unavailable" (or (get-in e [:body :message]) "The AI service didn't answer. Try again in a moment.")
      (or (get-in e [:body :message]) "Something went wrong. Try again."))))

(defn submit
  "Asks the agent `text`, with the conversation so far. Original: submit with
  ask-agent (the agent's prompt)."
  [db text]
  (let [text (str/trim (or text ""))]
    (if (or (str/blank? text) (not (flow/sub db ::can-submit?)))
      db
      (let [turn (random-uuid)
            w (workspace-id db)
            board (open-board-id db)
            db (-> db
                   (update-in [::root :messages] (fnil conj []) {:role :user :text text})
                   (update ::root assoc :in-turn? true :turn turn))
            messages (wire-messages (get-in db [::root :messages]))]
        (save! db)
        (-> (api/call! "ai.chat" (cond-> {:workspace-id w :messages messages} board (assoc :board-id board)))
            (.then (fn [{:keys [message tool-calls]}]
                     (flow/dispatch ::finish-turn turn
                                    {:role :assistant :text (if (str/blank? message) "Done." message)
                                     :tool-calls (mapv #(select-keys % [:name :input :error]) tool-calls)})))
            (.catch (fn [e]
                      (flow/dispatch ::finish-turn turn {:role :assistant :text (error-text e) :error? true}))))
        db))))

(flow/reg-event ::submit submit)

(defn stop
  "Stops waiting for the agent's answer. (What it already did to the boards stays.)
  Original: stop."
  [db]
  (let [db (update db ::root assoc :in-turn? false :turn nil)
        db (update-in db [::root :messages] (fnil conj []) {:role :assistant :text "Stopped." :error? true})]
    (save! db)
    db))

(flow/reg-event ::stop stop)
