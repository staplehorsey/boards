(ns board.timer.state
  "The timer. Original: board.timer.state (main.js:337299-337575, 500990-501080).
  A board has at most one running timer, kept as an item of the board, an
  :item-type :timer whose :data is the session:

      {:time-origin  when the numbers below were last set
       :remaining-ms what was left at :time-origin
       :total-ms     the duration
       :paused? :stopped? :finished?
       :started-by   the user who started it}

  Everyone who has the board open sees it count down (the item syncs like a
  comment does) and anyone who can edit it controls it. The setup (the
  duration chosen before it starts, the presets, editing the time) is local
  to this browser, in ::root.
  Sounds: the original streams two mp3 files from its CDN (a tick for each of
  the last ten seconds and the finishing chime); those can't be shipped, so
  the same two cues are synthesized with the Web Audio API."
  (:require [account.state.user]
            [app.snackbar.state :as snackbar]
            [app.transit :as transit]
            [board.tool.state :as tool]
            [items.state :as items]
            [items.state.select]
            [uni.flow :as flow]))

;; Subscriptions of namespaces that load the DOM (board.viewport.state,
;; board.voting.state): board.timer.views requires them, so they are there when
;; the timer is on screen, and this namespace stays loadable in the node tests.
(def ^:private focused-pane? (keyword "board.viewport.state" "focused-pane-viewport-key?"))
(def ^:private voting-panel-open? (keyword "board.voting.state" "start-panel-open?"))

(def max-ms
  "The longest a timer can run: 99 minutes and 59 seconds."
  5999000)

(defn timer-item? [item] (and (= :timer (:item-type item)) (not (:deleted item))))

(defn now-ms
  "The time to count from. Original: red.time/synced-now (vic), the clock
  shifted by the server's offset; the local clock is the server's here."
  []
  (.getTime (js/Date.)))

(defn- origin-ms [t] (when t (.getTime ^js t)))

(defn- synced-now [] (transit/now))

;; ---------------------------------------------------------------------------
;; The setup, local to this browser (oPh)

(flow/reg-sub ::root ::root)

(defn- update-root [db f & args] (apply update db ::root f args))

(defn set-collapsed "Original: QPh." [db collapsed?] (update-root db assoc :collapsed? collapsed?))
(defn set-duration-s "Original: TPh." [db seconds] (update-root db assoc :duration seconds))
(defn set-editing "Original: UPh." [db editing?] (update-root db assoc :editing? editing?))
(defn set-setup "Original: MPh." [db setup?] (update-root db assoc :setup? setup?))

(defn reset-setup
  "Forgets the chosen duration. Original: YPh."
  [db]
  (-> (set-editing db false) (update-root dissoc :duration)))

(defn close-setup "Original: ZPh." [db] (-> (set-setup db false) reset-setup))

(flow/reg-event ::set-collapsed set-collapsed)
(flow/reg-event ::set-duration-s set-duration-s)
(flow/reg-event ::set-editing set-editing)
(flow/reg-event ::set-setup set-setup)
(flow/reg-event ::reset-setup reset-setup)
(flow/reg-event ::close-setup close-setup)

(flow/reg-sub ::duration-s (fn [root] (:duration root)) [::root])
(flow/reg-sub ::editing? (fn [root] (when (:setup? root) (:editing? root))) [::root])
(flow/reg-sub ::show-presets?
              ;; Setting up and not yet on a duration. Original: XPh.
              (fn [root] (when (:setup? root) (not (or (:editing? root) (:duration root)))))
              [::root])

;; ---------------------------------------------------------------------------
;; The board's timer item and its session

(flow/reg-sub ::timer-item
              ;; The board's timer item (its id is kept when the items sync in the
              ;; original: tPh, rPh, uqm; here it's found among the children).
              (fn [children _file-id] (last (filter timer-item? (vals children))))
              (fn [file-id] [:items.state/parent-children file-id]))

(flow/reg-sub ::session
              ;; The item's data unless it is empty (a closed timer). Original: uPh.
              (fn [item _file-id] (when-let [data (:data item)] (when (seq data) data)))
              (fn [file-id] [::timer-item file-id]))

(defn remaining-ms-at
  "What a session has left at `now` (ms). Original: yPh."
  [{:keys [time-origin remaining-ms paused? stopped?]} now]
  (cond
    (or stopped? paused? (and remaining-ms (nil? time-origin))) remaining-ms
    (or (nil? remaining-ms) (nil? time-origin)) 0
    :else (max 0 (- (+ (origin-ms time-origin) remaining-ms) now))))

(flow/reg-sub ::remaining-ms
              (fn [session _file-id] (remaining-ms-at session (now-ms)))
              (fn [file-id] [::session file-id]))

(flow/reg-sub ::end-time-epoch
              ;; When a running timer ends (ms). Original: APh.
              (fn [{:keys [time-origin remaining-ms paused? stopped? finished?]} _file-id]
                (when (and time-origin remaining-ms (not paused?) (not stopped?) (not finished?))
                  (+ (origin-ms time-origin) remaining-ms)))
              (fn [file-id] [::session file-id]))

(defn seconds "Whole seconds of `ms`. Original: BPh." [ms] (js/Math.round (/ ms 1000)))

(flow/reg-sub ::remaining-s (fn [ms _file-id] (seconds ms)) (fn [file-id] [::remaining-ms file-id]))
(flow/reg-sub ::total-s (fn [{:keys [total-ms]} _file-id] (seconds total-ms)) (fn [file-id] [::session file-id]))
(flow/reg-sub ::paused? (fn [session _] (:paused? session)) (fn [file-id] [::session file-id]))
(flow/reg-sub ::stopped? (fn [session _] (:stopped? session)) (fn [file-id] [::session file-id]))
(flow/reg-sub ::finished? (fn [session _] (:finished? session)) (fn [file-id] [::session file-id]))
(flow/reg-sub ::started?
              (fn [{:keys [session stopped?]} _] (when session (not stopped?)))
              (fn [file-id] {:session [::session file-id] :stopped? [::stopped? file-id]}))
(flow/reg-sub ::running?
              (fn [{:keys [started? paused?]} _] (when started? (not paused?)))
              (fn [file-id] {:started? [::started? file-id] :paused? [::paused? file-id]}))
(flow/reg-sub ::host (fn [session _] (:started-by session)) (fn [file-id] [::session file-id]))
(flow/reg-sub ::is-host?
              (fn [{:keys [host user-id]} _] (= host user-id))
              (fn [file-id] {:host [::host file-id] :user-id [:account.state.user/user-id]}))

(flow/reg-sub ::collapsed?
              ;; Folded to its pill: always in a pane that isn't focused, else as
              ;; chosen, else for everyone but who started it. Original: PPh.
              (fn [{:keys [focused? root is-host?]} _vk]
                (if (not focused?)
                  true
                  (let [c (:collapsed? root)] (if (nil? c) (not is-host?) c))))
              (fn [vk] {:focused? [focused-pane? vk]
                        :root [::root]
                        :is-host? [::is-host? (:file-id vk)]}))

(flow/reg-sub ::right-offset
              ;; Clear of the voting panel when it's open. Original: RPh over
              ;; board.voting.state/popup-visible?.
              (fn [popup? _vk] (if popup? 390 20))
              (fn [_vk] [voting-panel-open?]))

;; ---------------------------------------------------------------------------
;; Starting, pausing and the rest. Each writes the timer item.

(defn- write-item [db item data]
  (items/upsert-item-and-sync db (assoc item :data data)))

(defn- item-for [db file-id]
  (or (flow/sub db ::timer-item file-id)
      {:item-id (random-uuid) :parent-id file-id :item-type :timer :created (transit/now)
       :access :readwrite :owned? true}))

(defn start-timer
  "Starts a timer of `seconds` (a new item, or the board's, restarted), and
  closes the setup. Original: $Ph."
  [db file-id seconds]
  (if (pos? seconds)
    (let [ms (* seconds 1000)
          item (item-for db file-id)]
      (-> (close-setup db)
          (write-item item {:paused? false :time-origin (synced-now) :remaining-ms ms :total-ms ms
                            :started-by (flow/sub db :account.state.user/user-id)})))
    db))

(defn- update-session [db file-id f]
  (if-let [item (flow/sub db ::timer-item file-id)]
    (write-item db item (f (:data item)))
    db))

(defn add-seconds
  "Adds time to the timer (up to 99:59). Original: aQh."
  [db file-id seconds]
  (let [ms (* seconds 1000) left (flow/sub db ::remaining-ms file-id)]
    (update-session db file-id
                    (fn [data] (merge data {:time-origin (synced-now)
                                            :remaining-ms (min (+ left ms) max-ms)
                                            :total-ms (min (+ (:total-ms data) ms) max-ms)})))))

(defn pause-timer "Original: bQh." [db file-id]
  (let [left (flow/sub db ::remaining-ms file-id)]
    (update-session db file-id #(merge % {:paused? true :time-origin (synced-now) :remaining-ms left}))))

(defn resume-timer "Original: cQh." [db file-id]
  (update-session db file-id #(merge % {:paused? false :time-origin (synced-now)})))

(defn stop-timer
  "Stops it, leaving the full time to restart from. Original: dQh."
  [db file-id]
  (update-session db file-id #(merge % {:stopped? true :paused? false :time-origin (synced-now)
                                        :remaining-ms (:total-ms %)})))

(defn close-timer
  "Takes the timer down: its item keeps no session. Original: eQh."
  [db file-id]
  (let [item (flow/sub db ::timer-item file-id)
        db (close-setup db)]
    (if item (write-item db item {}) db)))

(flow/reg-event ::start-timer start-timer)
(flow/reg-event ::add-seconds add-seconds)
(flow/reg-event ::pause-timer pause-timer)
(flow/reg-event ::resume-timer resume-timer)
(flow/reg-event ::stop-timer stop-timer)
(flow/reg-event ::close-timer close-timer)

;; ---------------------------------------------------------------------------
;; Sound

(defonce ^:private audio (atom nil))
(defonce ^:private audio-ready? (atom false))

(def ^:private AudioContext
  (when (exists? js/window) (or (.-AudioContext js/window) (.-webkitAudioContext js/window))))

(flow/reg-sub ::audio-ready? (fn [_db] @audio-ready?))

(defn- buffer
  "A mono buffer of `seconds`, each sample from (f t)."
  [^js ctx seconds f]
  (let [rate (.-sampleRate ctx)
        n (js/Math.floor (* seconds rate))
        buf (.createBuffer ctx 1 n rate)
        data (.getChannelData buf 0)]
    (dotimes [i n] (aset data i (f (/ i rate))))
    buf))

(defn- tone [hz t seconds] (* (js/Math.sin (* 2 js/Math.PI hz t)) (js/Math.exp (* -1 (/ t seconds)))))

(defonce ^:private sounds (atom {}))

(defn- make-sounds!
  "The two cues. Original: loaded from mp3 files (mPh)."
  [^js ctx]
  (reset! sounds
          {::tick (buffer ctx 0.12 #(* 0.4 (tone 1200 % 0.025)))
           ::finish (buffer ctx 1.2 (fn [t] (* 0.45 (+ (tone 880 t 0.35)
                                                       (if (> t 0.25) (tone 1100 (- t 0.25) 0.35) 0)
                                                       (if (> t 0.5) (tone 1320 (- t 0.5) 0.45) 0)))))}))

(defn init-audio!
  "Creates the audio context (it runs once the page has had a gesture).
  Original: iPh, fPh."
  []
  (when (and AudioContext (nil? @audio))
    (let [ctx (AudioContext.)
          resume #(when (not= "running" (.-state ctx)) (.resume ctx))]
      (reset! audio ctx)
      (make-sounds! ctx)
      (reset! audio-ready? (= "running" (.-state ctx)))
      (.addEventListener ctx "statechange" #(reset! audio-ready? (= "running" (.-state ctx))))
      (doseq [ev ["pointerdown" "keydown"]] (.addEventListener js/document ev resume #js {:once true})))))

(defn- play! [k]
  (when-let [^js ctx @audio]
    (when-let [buf (get @sounds k)]
      (let [src (.createBufferSource ctx)]
        (set! (.-buffer src) buf)
        (.connect src (.-destination ctx))
        (.start src)))))

(flow/reg-sub ::muted?
              ;; No sound while the browser holds the audio back, or when the user
              ;; muted it. Original: fQh.
              (fn [{:keys [user ready?]}] (boolean (or (not ready?) (get-in user [:data :timer-muted?]))))
              {:user [:account.state.user/user] :ready? [::audio-ready?]})

(flow/reg-sub ::should-play?
              ;; While it runs and hasn't finished, unmuted. Original: nQh.
              (fn [{:keys [running? finished? muted?]} _file-id] (when running? (and (not finished?) (not muted?))))
              (fn [file-id] {:running? [::running? file-id] :finished? [::finished? file-id] :muted? [::muted?]}))

(defn mute "Original: jQh." [db] (account.state.user/update-user-data db [:timer-muted?] true))
(defn unmute "Original: kQh." [db] (account.state.user/update-user-data db [:timer-muted?] false))

(flow/reg-event ::mute mute)
(flow/reg-event ::unmute unmute)

(flow/reg-event ::init-sounds (fn [db] (init-audio!) db))

(defn play-tick "Original: rQh." [db file-id]
  (when (flow/sub db ::should-play? file-id) (play! ::tick))
  db)

(defn play-finish "Original: gQh." [db file-id]
  (when (flow/sub db ::should-play? file-id) (play! ::finish))
  db)

(flow/reg-event ::play-tick play-tick)
(flow/reg-event ::play-finish play-finish)

(defn finish
  "The countdown reached zero: marks the timer finished and chimes (or, when
  the sound is muted, says so in a snackbar). Original: hQh."
  [db file-id]
  (let [item (flow/sub db ::timer-item file-id)]
    (if (or (nil? item) (get-in item [:data :finished?]))
      db
      (-> (if (flow/sub db ::muted?)
            (snackbar/show-snackbar db {:title "Timer is up" :duration :long :icon :check-square-outline-20
                                        :icon-color "oklch(73% 0.108778 184)"})
            (play-finish db file-id))
          (write-item item (merge (:data item) {:finished? true :time-origin (synced-now) :remaining-ms 0}))))))

(flow/reg-event ::finish finish)

;; ---------------------------------------------------------------------------
;; The tool

(defmethod tool/pri-tool :timer [k]
  {:key k :type :timer :icon :timer-20 :tooltip "Add timer" :always-available? true})

(defn select-timer-tool
  "Opens the setup. Original: NPh (which also records a :toolbar-item-select usage event)."
  [db]
  (-> (set-setup db true) (tool/select-pri-tool :timer)))

(flow/reg-event ::select-timer-tool select-timer-tool)
