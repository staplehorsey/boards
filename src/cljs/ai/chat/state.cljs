(ns ai.chat.state
  "The AI chat sidebar: the agent panel that opens with defmod-. (the command
  Agent). Original: ai.chat.state (open?, fullscreen?, sidebar-width,
  current-sidebar-width, resizing?, messages, in-turn messages, submit,
  starter prompts, chats, ai-chat-model; main.js:296380-299200, 485658-487110),
  ai.chat.state.session (current-chat-id, restore-chat), ai.chat.attachments
  (add-files, attachments) and ai.mcp.confirm (mcp-confirm).
  The original runs its agent in the browser against a hosted model service;
  here the server runs it (docs/SERVER.md, `ai.chat`): the page sends the
  person's turn (text, images) with the chat's id and the board that is open,
  and gets the agent's answer with the tool calls it made on the way (they
  edit boards as the user, so the edits come back through live sync). The
  chats are kept on the server, so any device restores them: the panel opens
  on the chat this browser had open, else the latest. When the agent wants
  to delete, the server waits for the person (\"Delete items?\"), and the panel
  answers. The model is one of the server's (`ai.models`), chosen per browser.
  With no AI on the server (no ANTHROPIC_API_KEY, and no AI_KEYS_SECRET for
  keys people bring: `ai?` false) the entry points still show, and the panel
  says how to turn it on (ai.chat.views)."
  (:require [account.state.user]
            [app.api :as api]
            [app.pane.layout.state]
            [app.snackbar.state]
            [board.selection.state]
            [clojure.string :as str]
            [uni.flow :as flow]
            [workspace.state.get]))

(def default-width "Original: the sidebar's default width." 400)
(def min-width 320)

(defn- storage-get [k] (try (js/localStorage.getItem k) (catch :default _ nil)))
(defn- storage-set! [k v] (try (if (some? v) (js/localStorage.setItem k v) (js/localStorage.removeItem k)) (catch :default _ nil)))

(defn- workspace-id [db] (flow/sub db :workspace.state.get/active-workspace-id))

(defn- prefs-key [w] (str "boards.ai-chat." w))
(def ^:private model-key "boards.ai-model")

(defn- read-prefs [w]
  (or (some-> (storage-get (prefs-key w)) (#(try (js->clj (js/JSON.parse %) :keywordize-keys true) (catch :default _ nil))))
      {}))

(defn- save-prefs!
  "Keeps, in this browser, the chat open in the workspace and whether the
  examples are hidden."
  [db]
  (let [{:keys [chat-id starter-dismissed? workspace-id]} (::root db)]
    (when workspace-id
      (storage-set! (prefs-key workspace-id)
                    (js/JSON.stringify (clj->js {:chat-id (some-> chat-id str) :starter-dismissed? (boolean starter-dismissed?)}))))))

;; ---------------------------------------------------------------------------
;; What the panel shows

(flow/reg-sub ::root (fn [db] (::root db)))
;; Sending a message with ⌘/Ctrl+Enter (Enter makes a new line) instead of
;; Enter (Shift+Enter makes a new line): a preference. Original: QMe, RMe, SMe.
(def ^:private submit-path [:ai-chat :submit-with-defmod-enter?])
(flow/reg-sub ::submit-with-defmod-enter? (fn [user] (boolean (get-in user (into [:data] submit-path)))) [:account.state.user/user])
(flow/reg-event ::set-submit-with-defmod-enter
                (fn [db on?] (account.state.user/update-user-data db submit-path on?)))

;; Whether the agent's entry points show (the titlebar's button, the command,
;; defmod-., "Ask agent..."): for a workspace's editors, with a server. They show
;; whether or not the server has AI: without it, the panel says how to turn it
;; on (`enabled?`). Original: ai.chat.state/available?.
(flow/reg-sub ::available?
              (fn [db] (boolean (and (api/server-mode?) (:user db) (not (get-in db [:user :visitor?]))
                                     (not (flow/sub db :workspace.state.get/guest?))
                                     (flow/sub db :workspace.state.get/editor?)))))

;; Whether the agent can run: the server has an Anthropic key or lets people
;; bring their own (the user's ai? flag; ai.rs `enabled`).
(flow/reg-sub ::enabled?
              (fn [{:keys [available? user]}] (boolean (and available? (:ai? user))))
              {:available? [::available?] :user [:account.state.user/user]})

;; Whether people may bring their own AI keys to this server (AI_KEYS_SECRET).
(flow/reg-sub ::keys-possible? (fn [user] (boolean (:ai-keys? user))) [:account.state.user/user])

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
(flow/reg-sub ::current-chat-id (fn [root] (:chat-id root)) [::root])
(flow/reg-sub ::chats (fn [root] (:chats root)) [::root])
(flow/reg-sub ::confirm (fn [root] (:confirm root)) [::root])
(flow/reg-sub ::attachments (fn [root] (:attachments root)) [::root])
(flow/reg-sub ::models (fn [root] (:models root)) [::root])
;; No AI key anywhere yet (neither the server's, the workspace's nor the
;; person's): the panel shows how to add one (Settings → AI, ai_keys.rs).
(flow/reg-sub ::setup? (fn [root] (boolean (:setup? root))) [::root])
;; Whether the workspace lets its people use their own key (ai.models, when no key is in use).
(flow/reg-sub ::personal-keys? (fn [root] (:personal-keys? root)) [::root])
(flow/reg-sub ::model (fn [root] (:model root)) [::root])
(flow/reg-sub ::create-parent-id (fn [root] (:create-parent-id root)) [::root])
(flow/reg-sub ::input-highlighted? (fn [root] (boolean (:input-highlighted? root))) [::root])

;; Whether "Ask agent..." is offered (create menus, the folder's create row,
;; a tabbed folder's add-page menu). Original: ask-agent-available?.
(flow/reg-sub ::ask-agent-available? identity [::available?])

;; The room the open panel takes from the page. Original: current-sidebar-width.
(flow/reg-sub ::current-sidebar-width
              (fn [{:keys [available? open? fullscreen? sidebar-width]}]
                (if (and available? open? (not fullscreen?)) sidebar-width 0))
              {:available? [::available?] :open? [::open?] :fullscreen? [::fullscreen?] :sidebar-width [::sidebar-width]})

(defn title-of
  "A chat's name: its first question on one line, or \"New chat\". Original:
  the chat item's title."
  [text]
  (let [one-line (str/trim (str/replace (or text "") #"\s+" " "))]
    (cond (str/blank? one-line) "New chat"
          (> (count one-line) 40) (str (subs one-line 0 39) "…")
          :else one-line)))

(flow/reg-sub ::title
              (fn [messages]
                (title-of (some #(when (= :user (:role %)) (:text %)) messages)))
              [::messages])

(flow/reg-sub ::uploading?
              (fn [attachments] (boolean (some #(= :loading (:status %)) attachments)))
              [::attachments])

(flow/reg-sub ::can-submit?
              (fn [{:keys [in-turn? enabled? uploading?]}] (and enabled? (not in-turn?) (not uploading?)))
              {:in-turn? [::in-turn?] :enabled? [::enabled?] :uploading? [::uploading?]})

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
;; The chats on the server

(defn- from-server
  "A saved turn as the panel holds it."
  [{:keys [role text tool-calls error images]}]
  (cond-> {:role (if (= "user" role) :user :assistant) :text (or text "")}
    (seq tool-calls) (assoc :tool-calls (mapv #(select-keys % [:name :input :error]) tool-calls))
    error (assoc :error? true)
    (seq images) (assoc :images (mapv #(select-keys % [:media-type :data]) images))))

(defn- fetch-chats!
  "Reads the person's chats in the workspace; `then` gets them."
  [w then]
  (-> (api/call! "ai.list-chats" {:workspace-id w})
      (.then (fn [chats] (flow/dispatch ::chats-loaded w (vec chats) then)))
      (.catch (fn [_] nil))))

(defn- fetch-chat! [w id]
  (-> (api/call! "ai.get-chat" {:chat-id id})
      (.then (fn [chat] (flow/dispatch ::chat-loaded w id chat)))
      (.catch (fn [_] (flow/dispatch ::chat-loaded w id nil)))))

(flow/reg-event ::chats-loaded
                (fn [db w chats then]
                  (if (= w (get-in db [::root :workspace-id]))
                    (let [db (assoc-in db [::root :chats] chats)]
                      (if then (then db chats) db))
                    db)))

(defn- restore-chat
  "Opens the chat this browser had open, else the latest. Original:
  ai.chat.state.agent/restore-chat."
  [db chats]
  (let [{:keys [workspace-id] :as root} (::root db)
        wanted (:chat-id (read-prefs workspace-id))
        chat (or (some #(when (= wanted (str (:chat-id %))) %) chats) (first chats))]
    (if (and chat (:restore? root) (nil? (:chat-id root)) (empty? (:messages root)))
      (do (fetch-chat! workspace-id (:chat-id chat))
          (assoc-in db [::root :chat-id] (:chat-id chat)))
      db)))

(flow/reg-event ::chat-loaded
                (fn [db w id chat]
                  (if (and (= w (get-in db [::root :workspace-id])) (= (str id) (str (get-in db [::root :chat-id]))))
                    (if chat
                      (update db ::root assoc
                              :messages (mapv from-server (:messages chat))
                              :confirm (when-let [c (:confirm chat)]
                                         (assoc c :deadline (+ (js/Date.now) (* 1000 (or (:timeout-seconds c) 20)))))
                              :in-turn? (boolean (:confirm chat)) :turn (when (:confirm chat) (random-uuid)))
                      (update db ::root assoc :chat-id nil :messages []))
                    db)))

(flow/reg-event ::models-loaded
                (fn [db {:keys [models default setup?] :as body}]
                  (let [saved (storage-get model-key)
                        model (if (some #(= saved (:id %)) models) saved default)]
                    (update db ::root assoc :models (vec models) :model model :setup? (boolean setup?)
                            :personal-keys? (get body :personal-keys? true)))))

(defn load-models
  "The models of the key in use in the workspace (ai.models): the server's,
  or the person's or workspace's own (ai_keys.rs)."
  [db]
  (when-let [w (workspace-id db)]
    (-> (api/call! "ai.models" {:workspace-id w}) (.then #(flow/dispatch ::models-loaded %)) (.catch (fn [_] nil))))
  db)

(flow/reg-event ::load-models load-models)

(defn load-chat
  "When the panel shows for a workspace: the models, the chats, and the chat
  to open."
  [db]
  (let [w (workspace-id db)]
    (if (or (nil? w) (= w (get-in db [::root :workspace-id])) (not (flow/sub db ::enabled?)))
      db
      (let [prefs (read-prefs w)]
        (load-models db)
        (fetch-chats! w restore-chat)
        (update db ::root assoc :workspace-id w :chat-id nil :messages [] :chats [] :confirm nil :attachments []
                :in-turn? false :turn nil :starter-dismissed? (boolean (:starter-dismissed? prefs))
                :restore? (nil? (get-in db [::root :create-parent-id])))))))

(flow/reg-event ::load-chat load-chat)

(defn open-chat
  "Opens a saved chat. Original: the chat menu's rows (Igg)."
  [db id]
  (let [w (get-in db [::root :workspace-id])
        db (update db ::root assoc :chat-id id :messages [] :confirm nil :in-turn? false :turn nil :create-parent-id nil)]
    (save-prefs! db)
    (fetch-chat! w id)
    db))

(flow/reg-event ::open-chat open-chat)

(defn set-model
  "The model the agent runs on, kept in this browser. Original: set-ai-chat-model."
  [db id]
  (storage-set! model-key id)
  (assoc-in db [::root :model] id))

(flow/reg-event ::set-model set-model)

;; ---------------------------------------------------------------------------
;; Attachments (images). Original: ai.chat.attachments.upload/add-files (JJe):
;; jpg, png, gif, webp, svg and avif under 20 MB, scaled to at most 2048 px.
;; The model reads png, jpeg, gif and webp up to 5 MB: others become png, and
;; one still too big a jpeg.

(def ^:private accepted-types #{"image/jpeg" "image/png" "image/gif" "image/webp" "image/svg+xml" "image/avif"})
(def ^:private model-types #{"image/jpeg" "image/png" "image/gif" "image/webp"})
(def ^:private max-file-bytes (* 20 1024 1024))
(def ^:private max-model-bytes (* 5 1000 1000))
(def ^:private max-side 2048)
(def max-attachments 5)

(defn- load-image [url]
  (js/Promise. (fn [resolve reject]
                 (let [img (js/Image.)]
                   (set! (.-onload img) #(resolve img))
                   (set! (.-onerror img) reject)
                   (set! (.-src img) url)))))

(defn- draw [img w h type quality]
  (js/Promise. (fn [resolve reject]
                 (let [c (.createElement js/document "canvas")]
                   (set! (.-width c) w)
                   (set! (.-height c) h)
                   (let [ctx (.getContext c "2d")]
                     (when (= type "image/jpeg")
                       (set! (.-fillStyle ctx) "#fff")
                       (.fillRect ctx 0 0 w h))
                     (.drawImage ctx img 0 0 w h))
                   (.toBlob c (fn [b] (if b (resolve b) (reject (js/Error. "encode")))) type quality)))))

(defn- base64-of [^js blob]
  (js/Promise. (fn [resolve reject]
                 (let [r (js/FileReader.)]
                   (set! (.-onload r) #(resolve (second (str/split (.-result r) #"," 2))))
                   (set! (.-onerror r) reject)
                   (.readAsDataURL r blob)))))

(defn- normalize
  "A promise of the image as the model takes it: {:media-type :data}."
  [^js file]
  (let [url (js/URL.createObjectURL file)
        type (.-type file)]
    (-> (load-image url)
        (.then (fn [^js img]
                 (let [w (max 1 (.-naturalWidth img)) h (max 1 (.-naturalHeight img))
                       scale (min 1 (/ max-side (max w h)))
                       tw (max 1 (js/Math.round (* w scale))) th (max 1 (js/Math.round (* h scale)))
                       convert? (not (model-types type))]
                   (if (or convert? (< scale 1) (> (.-size file) max-model-bytes))
                     (-> (draw img tw th (if (or convert? (= type "image/gif")) "image/png" type) 0.9)
                         (.then (fn [^js b] (if (> (.-size b) max-model-bytes) (draw img tw th "image/jpeg" 0.85) b))))
                     (js/Promise.resolve file)))))
        (.then (fn [^js blob] (.then (base64-of blob) (fn [data] {:media-type (.-type blob) :data data}))))
        (.finally #(js/URL.revokeObjectURL url)))))

(defn add-files
  "Attaches images to the next question: dropped, pasted or picked."
  [db files]
  (reduce
   (fn [db ^js file]
     (let [type (.-type file)]
       (cond
         (not (accepted-types type))
         (app.snackbar.state/show-error db {:title "File type not supported" :description "Supported: jpg, png, gif, webp, svg, avif."})
         (> (.-size file) max-file-bytes)
         (app.snackbar.state/show-error db {:title "File too large" :description "Images must be smaller than 20 MB."})
         (>= (count (get-in db [::root :attachments])) max-attachments)
         (app.snackbar.state/show-warning db {:title (str "Up to " max-attachments " images at a time")})
         :else
         (let [id (random-uuid)]
           (-> (normalize file)
               (.then #(flow/dispatch ::attachment-ready id %))
               (.catch (fn [e]
                         (js/console.warn "Attachment normalization failed" e)
                         (flow/dispatch ::remove-attachment id)
                         (flow/dispatch :app.snackbar.state/show-error {:title "Couldn't read the image"}))))
           (update-in db [::root :attachments] (fnil conj []) {:id id :name (.-name file) :status :loading})))))
   db
   files))

(flow/reg-event ::add-files add-files)

(flow/reg-event ::attachment-ready
                (fn [db id image]
                  (update-in db [::root :attachments]
                             (fn [as] (mapv #(if (= id (:id %)) (merge % image {:status :ready}) %) as)))))

(defn remove-attachment [db id]
  (update-in db [::root :attachments] (fn [as] (filterv #(not= id (:id %)) as))))

(flow/reg-event ::remove-attachment remove-attachment)

;; ---------------------------------------------------------------------------
;; The conversation

(defn dismiss-starter-prompts [db] (-> (assoc-in db [::root :starter-dismissed?] true) (doto save-prefs!)))
(defn undismiss-starter-prompts [db] (-> (assoc-in db [::root :starter-dismissed?] false) (doto save-prefs!)))
(flow/reg-event ::dismiss-starter-prompts dismiss-starter-prompts)
(flow/reg-event ::undismiss-starter-prompts undismiss-starter-prompts)

(defn new-chat
  "Starts again with an empty conversation (it is saved with its first
  question). Original: new-chat."
  [db]
  (let [db (update db ::root assoc :chat-id nil :messages [] :in-turn? false :turn nil :confirm nil :attachments []
                   :create-parent-id nil)]
    (save-prefs! db)
    db))

(flow/reg-event ::new-chat new-chat)

(defn ask-agent
  "\"Ask agent...\" from a folder: a new chat whose new boards, docs and
  folders go in that folder, with the input ready. Original: Fgg
  (ai.chat.state.agent/ask-agent with the create context)."
  [db {:keys [parent-id]}]
  (if (flow/sub db ::available?)
    (-> db
        new-chat
        (set-open true)
        (update ::root assoc :create-parent-id parent-id :input-highlighted? true :focus-input (random-uuid)))
    db))

(flow/reg-event ::ask-agent ask-agent)

(flow/reg-event ::clear-create-context (fn [db] (update db ::root dissoc :create-parent-id)))
(flow/reg-event ::clear-input-highlight (fn [db] (update db ::root dissoc :input-highlighted?)))
(flow/reg-sub ::focus-input (fn [root] (:focus-input root)) [::root])

(defn- open-board-id
  "The board the user has open, which the agent is told about."
  [db]
  (let [item (flow/sub db :app.pane.layout.state/active-item)]
    (when (and item (= :file (:item-type item))) (:item-id item))))

(defn- selected-ids
  "The objects selected on board `board` (in any of its viewports), which the
  agent is told about: \"this\" means them (e.g. a sequence diagram it then
  reads and edits, server/src/agent_sequence.rs)."
  [db board]
  (when board
    (->> (vals (get-in db [:items board :woc :viewports]))
         (mapcat #(get-in % [:board.selection.state/root :selected-object-ids]))
         distinct
         (take 20)
         (mapv str))))

(defn- finish-turn
  "The agent's answer to turn `turn`, unless the user stopped or started over."
  [db turn message]
  (if (= turn (get-in db [::root :turn]))
    (let [w (get-in db [::root :workspace-id])]
      (fetch-chats! w nil)
      (-> db
          (update-in [::root :messages] (fnil conj []) message)
          (update ::root assoc :in-turn? false :turn nil :confirm nil)))
    db))

(flow/reg-event ::finish-turn finish-turn)

(defn- ask-to-confirm
  "The agent waits for the person to confirm a delete."
  [db turn confirm]
  (if (= turn (get-in db [::root :turn]))
    (assoc-in db [::root :confirm]
              (assoc confirm :deadline (+ (js/Date.now) (* 1000 (or (:timeout-seconds confirm) 20)))))
    db))

(flow/reg-event ::ask-to-confirm ask-to-confirm)

(defn- error-text [e]
  (let [code (get-in e [:body :error])]
    (case code
      "ai-disabled" "AI isn't set up on this server."
      ;; Original: "You’ve used all of your AI credits." (lhg), on the server's 402.
      "ai-credits-exhausted" "You’ve used all of your AI credits."
      "ai-no-key" "Add an AI key to use the agent."
      "ai-unavailable" (or (get-in e [:body :message]) "The AI service didn't answer. Try again in a moment.")
      (or (get-in e [:body :message]) "Something went wrong. Try again."))))

(defn- send!
  "Calls ai.chat for turn `turn` and handles its answer."
  [turn params]
  (-> (api/call! "ai.chat" params)
      (.then (fn [{:keys [message tool-calls confirm]}]
               (if confirm
                 (flow/dispatch ::ask-to-confirm turn confirm)
                 (flow/dispatch ::finish-turn turn
                                {:role :assistant :text (if (str/blank? message) "Done." message)
                                 :tool-calls (mapv #(select-keys % [:name :input :error]) tool-calls)}))))
      (.catch (fn [e]
                (flow/dispatch ::finish-turn turn (cond-> {:role :assistant :text (error-text e) :error? true}
                                                    (= "ai-credits-exhausted" (get-in e [:body :error]))
                                                    (assoc :credits-exhausted? true)
                                                    (= "ai-no-key" (get-in e [:body :error]))
                                                    (assoc :no-key? true)))))))

(defn submit
  "Asks the agent `text`, with the images attached, in the open chat (a new
  one starts with it). Original: submit with ask-agent."
  [db text]
  (let [text (str/trim (or text ""))
        images (->> (get-in db [::root :attachments]) (filter #(= :ready (:status %))) (mapv #(select-keys % [:media-type :data])))]
    (if (or (and (str/blank? text) (empty? images)) (not (flow/sub db ::can-submit?)))
      db
      (let [turn (random-uuid)
            w (workspace-id db)
            chat-id (or (get-in db [::root :chat-id]) (random-uuid))
            board (open-board-id db)
            model (get-in db [::root :model])
            parent (get-in db [::root :create-parent-id])
            db (-> db
                   (update-in [::root :messages] (fnil conj []) (cond-> {:role :user :text text} (seq images) (assoc :images images)))
                   (update ::root assoc :in-turn? true :turn turn :chat-id chat-id :attachments [] :input-highlighted? false))]
        (save-prefs! db)
        ;; The turn's name: sent again (a timeout), it runs once (the server answers what it answered).
        (send! turn (cond-> {:workspace-id w :chat-id chat-id :text text :turn-id (str turn)}
                      (seq images) (assoc :images images)
                      board (assoc :board-id board)
                      (seq (selected-ids db board)) (assoc :selected-ids (selected-ids db board))
                      model (assoc :model model)
                      parent (assoc :parent-id parent)))
        db))))

(flow/reg-event ::submit submit)

(defn answer-confirm
  "The person's answer to \"Delete items?\": Deny, Always Allow, Delete, or
  no answer in time. Original: ai.mcp.confirm (zlg)."
  [db {:keys [approve? always? timeout?]}]
  (let [{:keys [confirm turn chat-id workspace-id]} (::root db)]
    (if-not (and confirm turn)
      db
      (do (send! turn {:workspace-id workspace-id :chat-id chat-id
                       :confirmation (cond-> {:id (:confirmation-id confirm) :approve (boolean approve?)}
                                       always? (assoc :always true)
                                       timeout? (assoc :timeout true))})
          (assoc-in db [::root :confirm] nil)))))

(flow/reg-event ::answer-confirm answer-confirm)

(defn stop
  "Stops waiting for the agent's answer. (What it already did to the boards stays.)
  Original: stop."
  [db]
  (-> db
      (update ::root assoc :in-turn? false :turn nil :confirm nil)
      (update-in [::root :messages] (fnil conj []) {:role :assistant :text "Stopped." :error? true})))

(flow/reg-event ::stop stop)
