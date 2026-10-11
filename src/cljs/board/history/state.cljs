(ns board.history.state
  "The board's time machine (history mode): the session of a pane that
  looks at the board's past, its changes on a timeline, and the snapshot of
  the board at the selected change. Original: board.history.state with its
  .session, .rev (looking back from now) and .fwd (replaying from the start)
  parts (main.js:265161-265480, 470100-470300).

  The log of changes lives on the server. The original fetches it a page at
  a time (items.list-log, 500 changes a page, from the newest backwards in
  .rev) and builds each snapshot from the changed items it holds.
  Our server keeps the log in its item_log table, written with every items
  write (docs/SERVER.md), and answers items.list-log {:item-id :limit
  :before-ktag?} with the board's changes newest first, or with :forward?
  true and :after-ktag? oldest first: [{:ktag n :time ms :user-id uuid :type
  created|updated|deleted :item-id uuid :item <the item as the change saved
  it> :before <as the previous change left it, nil when created>}] (the ktag
  is the change's stag). Items arrive in the wire form and are read as
  client items here. Looking back undoes the changes newer than the selected
  one with their :before; replaying applies them from the start.
  Without a server (the local app) fetching rejects, the session is
  :unavailable? and the panel says so."
  (:require [app.api :as api]
            [workspace.state.get]
            [items.sync.wire :as wire]
            [app.pane.state]
            [items.state]
            [uni.flow :as flow]))

(defn- session [db pane-id] (get-in db [::sessions pane-id]))

(defn- update-session [db pane-id f & args]
  (if (session db pane-id) (apply update-in db [::sessions pane-id] f args) db))

;; ---------------------------------------------------------------------------
;; The session (board.history.state.session)

(flow/reg-sub ::sessions ::sessions)
(flow/reg-sub ::session (fn [sessions pane-id] (get sessions pane-id)) [::sessions])

(flow/reg-sub ::history-mode? (fn [session _] (some? session)) (fn [pane-id] [::session pane-id]))
(flow/reg-sub ::reverse-mode? (fn [session _] (boolean (:reverse? session))) (fn [pane-id] [::session pane-id]))
(flow/reg-sub ::unavailable? (fn [session _] (boolean (:unavailable? session))) (fn [pane-id] [::session pane-id]))
(flow/reg-sub ::loading? (fn [session _] (boolean (:loading? session))) (fn [pane-id] [::session pane-id]))
(flow/reg-sub ::playing? (fn [session _] (boolean (:playing? session))) (fn [pane-id] [::session pane-id]))
(flow/reg-sub ::speed (fn [session _] (or (:speed session) 1)) (fn [pane-id] [::session pane-id]))
(flow/reg-sub ::show-current-state? (fn [session _] (boolean (:show-current? session))) (fn [pane-id] [::session pane-id]))
(flow/reg-sub ::changes (fn [session _] (:entries session)) (fn [pane-id] [::session pane-id]))
(flow/reg-sub ::selected-ktag (fn [session _] (:selected session)) (fn [pane-id] [::session pane-id]))
(flow/reg-sub ::hover-ktag (fn [session _] (:hover session)) (fn [pane-id] [::session pane-id]))
;; Looking back from now pages go older; replaying from the start they go newer.
(flow/reg-sub ::can-load-older-page?
              (fn [session _] (boolean (and session (:reverse? session) (:more? session) (not (:loading? session)))))
              (fn [pane-id] [::session pane-id]))
(flow/reg-sub ::can-load-newer-page?
              (fn [session _] (boolean (and session (not (:reverse? session)) (:more? session) (not (:loading? session)))))
              (fn [pane-id] [::session pane-id]))

(flow/reg-sub ::selected-change
              (fn [{:keys [entries selected]} _] (some #(when (= selected (:ktag %)) %) entries))
              (fn [pane-id] [::session pane-id]))

(defn- index-of [entries ktag] (first (keep-indexed (fn [i e] (when (= ktag (:ktag e)) i)) entries)))

(flow/reg-sub ::first-change-selected?
              (fn [{:keys [entries selected]} _] (and (seq entries) (= selected (:ktag (first entries)))))
              (fn [pane-id] [::session pane-id]))
(flow/reg-sub ::last-change-selected?
              (fn [{:keys [entries selected]} _] (and (seq entries) (= selected (:ktag (peek entries)))))
              (fn [pane-id] [::session pane-id]))

(def ^:private segment-gap-ms (* 60 1000))

(defn timeline-segments
  "The changes grouped into runs by one person within a minute of each
  other: [{:ktags [..] :user-id :start :end}], oldest first. Original:
  timeline-segments."
  [entries]
  (reduce (fn [segments {:keys [ktag time user-id]}]
            (let [{:keys [end] :as last-segment} (peek segments)]
              (if (and last-segment (= user-id (:user-id last-segment)) (<= (- time end) segment-gap-ms))
                (conj (pop segments) (-> last-segment (update :ktags conj ktag) (assoc :end time)))
                (conj segments {:ktags [ktag] :user-id user-id :start time :end time}))))
          [] entries))

(flow/reg-sub ::timeline-segments (fn [entries _] (timeline-segments entries)) (fn [pane-id] [::changes pane-id]))

;; ---------------------------------------------------------------------------
;; The snapshot at a change

(defn- entry-of?
  "Whether a change is to an item of one of `types`."
  [types {:keys [item before]}]
  (contains? types (:item-type (or item before))))

(def ^:private object-entry? (partial entry-of? #{:object}))

(def table-types "A board table's own items: its head and rows (the text of its cells)." #{:tb-head :tb-row})

(defn snapshot-rev
  "The board's objects (by id) as they were at change `ktag`, looking back
  from `current` (the objects now): the changes after it are undone, the
  earliest of each object's giving the object as it was before. Original:
  .rev's calc-next-rev-snapshot. With `types`, the items of those types instead."
  [current entries ktag & [types]]
  (let [kept? (if types (partial entry-of? types) object-entry?)
        later (sort-by :ktag (filter #(and (> (:ktag %) ktag) (kept? %)) entries))
        earliest (reduce (fn [m e] (if (contains? m (:item-id e)) m (assoc m (:item-id e) e))) {} later)]
    (reduce-kv (fn [objects id {:keys [before]}] (if before (assoc objects id before) (dissoc objects id)))
               current earliest)))

(defn snapshot-fwd
  "The board's objects as they were at change `ktag`, replaying the changes
  from the first. Original: .fwd's calc-next-snapshot. With `types`, the items
  of those types instead."
  [entries ktag & [types]]
  (let [kept? (if types (partial entry-of? types) object-entry?)]
    (reduce (fn [objects {:keys [type item-id item]}]
              (if (= :deleted type) (dissoc objects item-id) (assoc objects item-id item)))
            {} (sort-by :ktag (filter #(and (<= (:ktag %) ktag) (kept? %)) entries)))))

(defn- board-object? [item] (= :object (:item-type item)))

(flow/reg-sub ::selected-snapshot
              ;; The selected change's objects, by id; nil without a selection.
              (fn [{:keys [session objects]} _]
                (when-let [ktag (:selected session)]
                  (if (:reverse? session)
                    (snapshot-rev objects (:entries session) ktag)
                    (snapshot-fwd (:entries session) ktag))))
              (fn [pane-id]
                {:session [::session pane-id]
                 :objects [::current-objects pane-id]}))

(flow/reg-sub ::current-table-items
              (fn [items _] (into {} (filter (comp table-types :item-type val)) items))
              (fn [pane-id] [:items.state/parent-children [:app.pane.state/pane-item-id pane-id]]))

(flow/reg-sub ::selected-table-items
              ;; The board's tables' heads and rows at the selected change (what a restore
              ;; puts back with the objects: the text of the cells), by id.
              (fn [{:keys [session items]} _]
                (when-let [ktag (:selected session)]
                  (if (:reverse? session)
                    (snapshot-rev items (:entries session) ktag table-types)
                    (snapshot-fwd (:entries session) ktag table-types))))
              (fn [pane-id]
                {:session [::session pane-id]
                 :items [::current-table-items pane-id]}))

(flow/reg-sub ::current-objects
              (fn [items _] (into {} (filter (comp board-object? val)) items))
              (fn [pane-id] [:items.state/parent-children [:app.pane.state/pane-item-id pane-id]]))

(flow/reg-sub ::sorted-snapshot-objects
              ;; The snapshot's live objects in drawing order. Original: sorted-snapshot-objects.
              (fn [objects _] (->> (vals objects) (remove :deleted) (sort-by #(or (:order %) (:item-id %) "")) vec))
              (fn [pane-id] [::selected-snapshot pane-id]))

(def ^:private day-ms (* 24 60 60 1000))

(flow/reg-sub ::history-limit-days
              ;; Days of history the workspace's plan keeps; nil when unlimited.
              ;; Original: common.time-machine.state/time-machine-history-limit.
              (fn [workspace _]
                (let [limit (get-in workspace [:plan-features :time-machine-history-limit])]
                  (when (and (number? limit) (not (infinite? limit))) limit)))
              (fn [_pane-id] [:workspace.state.get/active-workspace]))

(defn restricted?
  "Whether `change` is older than `limit` days before `now` (nil limit:
  never). Original: restricted-change?."
  [change limit now]
  (boolean (and limit (:time change) (< (:time change) (- now (* limit day-ms))))))

(flow/reg-sub ::restricted-change?
              ;; Whether the selected change is older than the plan's history
              ;; reaches, so the board is shown blurred.
              (fn [{:keys [change limit]} _] (restricted? change limit (js/Date.now)))
              (fn [pane-id] {:change [::selected-change pane-id] :limit [::history-limit-days pane-id]}))

(defn history-shows-snapshot?
  "Whether the board shows the snapshot of the selected change in place of
  its objects (with the current state shown, they are ghosts besides it):
  all through history mode, as the original's viewer replaces the board (yYh
  hides the live sprite layer whenever history mode is on), so before a
  change is selected, or with no history, the board shows nothing of its own.
  Original: hide-in-history-mode."
  [db pane-id]
  (some? (session db pane-id)))

(flow/reg-sub ::hide-live-objects? (fn [db pane-id] (history-shows-snapshot? db pane-id)))

;; ---------------------------------------------------------------------------
;; Entering and leaving

(declare load-next-page)

(defn enter-history-mode
  "Opens a history session on the pane's board. By default it looks back
  from now: the newest changes are fetched and the last selected; with
  :reverse? false it replays from the first change. Original:
  enter-history-mode (dTh) with enter-rev-history-mode (IXe) and
  enter-fwd-history-mode (JWe)."
  [db pane-id & {:keys [reverse?] :or {reverse? true}}]
  (if (or (session db pane-id) (nil? (flow/sub db :app.pane.state/pane-item-id pane-id)))
    db
    (-> db
        (assoc-in [::sessions pane-id] {:file-id (flow/sub db :app.pane.state/pane-item-id pane-id)
                                        :reverse? reverse? :entries [] :selected nil :hover nil :playing? false
                                        :speed 1 :show-current? false :loading? false :more? true})
        (load-next-page pane-id))))

(flow/reg-event ::enter-history-mode enter-history-mode)

(defn exit-history-mode
  "Original: exit-history-mode."
  [db pane-id]
  (update db ::sessions dissoc pane-id))

(flow/reg-event ::exit-history-mode exit-history-mode)

;; ---------------------------------------------------------------------------
;; Loading the log

(def ^:private page-size 500)

(defn log-page-loaded
  "A page of the log arrived: the changes join those held, oldest first; a
  short page means the log's end. The first page selects the newest change
  (looking back) or the first (replaying). Original: fetch-log-page-res
  (NXe/OWe)."
  [db pane-id page]
  (if-not (session db pane-id)
    db
    (let [first-page? (empty? (:entries (session db pane-id)))
          db (update-session db pane-id
                             (fn [s]
                               (let [entries (->> (concat (:entries s) page)
                                                  (reduce (fn [m e] (assoc m (:ktag e) e)) (sorted-map))
                                                  vals vec)]
                                 (assoc s :entries entries :loading? false
                                        :more? (>= (or (:count (meta page)) (count page)) page-size)))))]
      (cond-> db
        (and first-page? (seq page))
        (update-session pane-id #(assoc % :selected (:ktag (if (:reverse? %) (peek (:entries %)) (first (:entries %))))))))))

(flow/reg-event ::log-page-loaded log-page-loaded)

(defn log-unavailable
  "The log could not be fetched."
  [db pane-id]
  (update-session db pane-id assoc :loading? false :unavailable? true :more? false))

(flow/reg-event ::log-unavailable log-unavailable)

(declare load-next-page)

(defn retry-loading
  "Tries the log again after it could not be fetched."
  [db pane-id]
  (if (:unavailable? (session db pane-id))
    (-> db (update-session pane-id assoc :unavailable? false :more? true) (load-next-page pane-id))
    db))

(flow/reg-event ::retry-loading retry-loading)

(defn- log-entry
  "A change as the server answers it, with its item read as a client item."
  [{:keys [item before user-id] :as entry}]
  (let [read-item (fn [item]
                    ;; The call answers ids already read as uuids; the wire form has strings.
                    (when item
                      (let [item (-> item (update :item-id str) (update :workspace-id str)
                                     (update :parent-id #(some-> % str)))]
                        (wire/wire->item (clj->js item) (uuid (:workspace-id item)) :read))))]
    (assoc entry
           :user-id (some-> user-id str uuid)
           :type (some-> (:type entry) keyword)
           :item-id (some-> (or (:item-id entry) (:item-id item)) str uuid)
           :item (read-item item)
           :before (read-item before))))

(defn- readable-entries
  "The page's changes as the client reads them. A version that can't be read is
  left out (and said in the console) rather than the whole log: the rest of
  the history still shows. (The length is the page's, for its end.)"
  [page]
  (with-meta (into [] (keep (fn [entry]
                              (try (log-entry entry)
                                   (catch :default e
                                     (js/console.warn "time machine: a version can't be read" (:ktag entry) e)
                                     nil))))
                   page)
    {:count (count page)}))

(defn- fetch-log-page!
  "Asks the server for a page of the log. Original: items.list-log."
  [file-id params pane-id]
  (-> (api/call! "items.list-log" (merge {:item-id file-id :limit page-size} params))
      (.then (fn [page] (flow/dispatch ::log-page-loaded pane-id (readable-entries page))))
      (.catch (fn [e]
                (js/console.warn "time machine: the history can't be loaded" e)
                (flow/dispatch ::log-unavailable pane-id)))))

(defn load-next-page
  "Fetches the next page: before the oldest change held when looking back,
  after the newest when replaying forward. Original: load-older-page,
  load-newer-page."
  [db pane-id]
  (let [{:keys [file-id entries loading? more? reverse?]} (session db pane-id)]
    (if (and file-id more? (not loading?))
      (do (fetch-log-page! file-id
                           (if reverse?
                             (cond-> {} (seq entries) (assoc :before-ktag (:ktag (first entries))))
                             (cond-> {:forward? true} (seq entries) (assoc :after-ktag (:ktag (peek entries)))))
                           pane-id)
          (update-session db pane-id assoc :loading? true))
      db)))

(flow/reg-event ::load-older-page load-next-page)
(flow/reg-event ::load-newer-page load-next-page)

;; ---------------------------------------------------------------------------
;; Selecting

(defn select-change
  "Selects the change `ktag` (stops playing at the end). Original: select-change."
  [db pane-id ktag]
  (update-session db pane-id assoc :selected ktag))

(flow/reg-event ::select-change select-change)

(defn- select-offset [db pane-id n]
  (let [{:keys [entries selected]} (session db pane-id)
        i (index-of entries selected)]
    (if-let [target (and i (nth entries (+ i n) nil))]
      (select-change db pane-id (:ktag target))
      db)))

(defn select-next-change [db pane-id] (select-offset db pane-id 1))
(defn select-prev-change [db pane-id] (select-offset db pane-id -1))
(defn select-first-change [db pane-id]
  (if-let [e (first (:entries (session db pane-id)))] (select-change db pane-id (:ktag e)) db))
(defn select-last-change [db pane-id]
  (if-let [e (peek (:entries (session db pane-id)))] (select-change db pane-id (:ktag e)) db))

(flow/reg-event ::select-next-change select-next-change)
(flow/reg-event ::select-prev-change select-prev-change)
(flow/reg-event ::select-first-change select-first-change)
(flow/reg-event ::select-last-change select-last-change)

(defn set-hover-ktag [db pane-id ktag] (update-session db pane-id assoc :hover ktag))
(defn reset-hover [db pane-id] (update-session db pane-id assoc :hover nil))
(flow/reg-event ::set-hover-ktag set-hover-ktag)
(flow/reg-event ::reset-hover reset-hover)

(defn set-show-current-state [db pane-id show?] (update-session db pane-id assoc :show-current? (boolean show?)))
(flow/reg-event ::set-show-current-state set-show-current-state)

;; ---------------------------------------------------------------------------
;; Playing through the changes

(defn set-playing
  "Starts or stops stepping through the changes towards now, one per second
  at speed 1. Original: set-playing, play-next-change."
  [db pane-id playing?]
  (let [s (session db pane-id)]
    (cond
      (nil? s) db
      (and playing? (not (:playing? s)))
      (-> (assoc-in db [::sessions pane-id :playing?] true)
          (flow/dispatch-delayed (/ 1000 (or (:speed s) 1)) ::play-next-change pane-id))
      :else (assoc-in db [::sessions pane-id :playing?] (boolean playing?)))))

(defn play-next-change
  "One step of playing: the next change is selected, and the next step
  follows unless that was the last. Original: play-next-change."
  [db pane-id]
  (let [s (session db pane-id)]
    (if-not (:playing? s)
      db
      (let [db (select-next-change db pane-id)
            s (session db pane-id)]
        (if (= (:selected s) (:ktag (peek (:entries s))))
          (assoc-in db [::sessions pane-id :playing?] false)
          (flow/dispatch-delayed db (/ 1000 (or (:speed s) 1)) ::play-next-change pane-id))))))

(flow/reg-event ::set-playing set-playing)
(flow/reg-event ::play-next-change play-next-change)

(defn set-speed [db pane-id speed] (update-session db pane-id assoc :speed speed))
(flow/reg-event ::set-speed set-speed)


