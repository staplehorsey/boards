(ns local.sync
  "Syncing chosen boards of the local library with a Boards server
  (docs/DISTRIBUTION.md, \"Sync of local boards\"), for the standalone web
  app and the desktop app once signed in (local.remote).

  A linked board (or folder) keeps its item ids on the server, in the
  workspace's My boards. The library keeps working offline; a sync round
  runs whenever it can reach the server:

  1. Pull: `items.sync` since the last stag; the changes to linked items (and
     to new items inside them) are ours.
  2. Merge, item by item, against the *base* (the version both sides last
     agreed on, kept as a signature): a side that changed since the base wins
     over one that didn't; when both changed, the local version wins and the
     server's is kept in the conflict list (and in the board's history on the
     server), so nothing is lost. An edit beats a delete either way.
  3. Push: the local changes, as `items.sync` writes (the wire format of
     items.sync.wire, as live sync writes them).

  Remote changes are applied with live sync's own merge
  (items.realtime.state/apply-remote-items), which also draws objects that
  come without a rendering."
  (:require [app.transit :as transit]
            [clojure.string :as str]
            [items.realtime.state :as realtime]
            [items.state :as items]
            [items.sync.wire :as wire]
            [local.browser-db :as browser-db]
            [local.library :as library]
            [local.remote :as remote]
            [local.sync.assets :as assets]
            [local.sync.merge :as rules]
            [local.windows :as windows]
            [reagent.core :as r]
            [uni.flow :as flow]))

(def ^:private storage-key "server-sync")
(def ^:private batch-size 200)

(defonce ^{:doc "{:server :workspace-id :section-id :stag
  :links {root-id {:linked ms}}
  :base {item-id {:sig :type :parent}}
  :conflicts [{:item-id :board-id :title :remote <wire JSON> :at ms}]}"}
  sync-state (r/atom nil))

(defonce ^{:doc "What the dialog shows: {:running? :last-sync ms :error message :offline?}"}
  status (r/atom {}))


;; ---------------------------------------------------------------------------
;; What's linked

(defn linked-subtree
  "The items of the linked root `root-id` and everything in it (deleted ones
  too: their deletion syncs), as {id item}."
  [db root-id]
  (loop [frontier [root-id]
         out (if-let [root (items/get-item db root-id)] {root-id root} {})]
    (let [children (->> frontier
                        (mapcat #(vals (items/children db %)))
                        (filter #(contains? wire/writable-types (:item-type %))))]
      (if (seq children)
        (recur (map :item-id children) (into out (map (juxt :item-id identity)) children))
        out))))

(defn local-items
  "{id item} of every linked item in the library."
  [db links]
  (reduce (fn [acc root-id] (merge acc (linked-subtree db root-id))) {} (keys links)))

(defn linked-root
  "The linked root that `item-id` lies in, or nil."
  [db links item-id]
  (loop [id item-id seen #{}]
    (cond
      (nil? id) nil
      (contains? links id) id
      (seen id) nil
      :else (recur (:parent-id (items/get-item db id)) (conj seen id)))))

(defn linked?
  "Whether `item-id` is synced (it, or a folder it's in, is linked)."
  [item-id]
  (some? (linked-root @flow/app-db (:links @sync-state) item-id)))

;; ---------------------------------------------------------------------------
;; Storage

(defn- serialize [s]
  (js/JSON.stringify
   (clj->js (-> s
                (update :workspace-id #(some-> % str))
                (update :section-id #(some-> % str))
                (update :links (fn [links] (into {} (map (fn [[k v]] [(str k) v])) links)))
                (update :base (fn [base] (into {} (map (fn [[k v]] [(str k) v])) base)))
                (update :conflicts (fn [cs] (mapv #(-> % (update :item-id str) (update :board-id str)
                                                       (update :remote (fn [w] (js/JSON.stringify w))))
                                                  cs)))))))

(defn- deserialize [text]
  (let [s (js->clj (js/JSON.parse text) :keywordize-keys true)
        ids (fn [m] (into {} (map (fn [[k v]] [(uuid (name k)) v])) m))]
    (-> s
        (update :workspace-id #(some-> % uuid))
        (update :section-id #(some-> % uuid))
        (update :links ids)
        (update :base ids)
        (update :conflicts (fn [cs] (mapv #(-> % (update :item-id uuid) (update :board-id (fn [b] (some-> b not-empty uuid)))
                                               (update :remote (fn [w] (js/JSON.parse w))))
                                          cs))))))

(defonce ^:private save-timer (atom nil))

(defn- save! []
  (js/clearTimeout @save-timer)
  (reset! save-timer
          (js/setTimeout
           (fn [] (-> (browser-db/put-value "state" storage-key (some-> @sync-state serialize))
                      (.catch #(js/console.warn "Could not keep the sync state" %))))
           300)))

(defn- load! []
  (-> (browser-db/get-value "state" storage-key)
      (.then (fn [text] (when (string? text) (reset! sync-state (deserialize text)))))
      (.catch (fn [e] (js/console.warn "Could not read the sync state" e)))))

;; ---------------------------------------------------------------------------
;; The server

(defn- sync-call!
  "items.sync on the connected server, as raw JSON (wire items stay JS)."
  [params]
  (let [{:keys [server token]} @remote/connection]
    (-> (js/fetch (str server "/api/items.sync")
                  #js {:method "POST" :credentials "omit" :mode "cors"
                       :headers #js {"content-type" "application/json" "authorization" (str "Bearer " token)}
                       :body (js/JSON.stringify #js {:params params})})
        (.then (fn [^js res]
                 (-> (.json res)
                     (.catch (fn [_] #js {}))
                     (.then (fn [^js body]
                              (when (= 401 (.-status res)) (swap! remote/connection assoc :revoked? true))
                              (if (.-ok res)
                                body
                                (throw (ex-info (or (.-message body) (str "The server answered " (.-status res)))
                                                {:status (.-status res) :code (.-error body)})))))))))))

(defn- workspace-roots
  "The workspace's My boards section (items.list of the workspace)."
  [workspace-id]
  (-> (remote/call! "items.list" {:parent-id workspace-id})
      (.then (fn [children]
               (let [section (some #(when (and (= "section" (:item-type %))
                                               (not (:team-id (wire/decode-data (:data %)))))
                                      %)
                                   children)]
                 (when-not section (throw (ex-info "This workspace has no My boards section" {})))
                 {:section-id (:item-id section)})))))

(defn- ensure-state!
  "The sync state for the connected server and workspace (a fresh one when
  either changed)."
  []
  (let [{:keys [server workspace-id]} @remote/connection
        s @sync-state]
    (if (and s (= server (:server s)) (= workspace-id (:workspace-id s)) (:section-id s))
      (js/Promise.resolve s)
      (-> (js/Promise.all #js [(workspace-roots workspace-id) (remote/call! "items.get-last-stag" {:workspace-id workspace-id})])
          (.then (fn [[{:keys [section-id]} {:keys [stag]}]]
                   (reset! sync-state {:server server :workspace-id workspace-id :section-id section-id
                                       :stag (or stag 0) :links {} :base {} :conflicts []})
                   (save!)
                   @sync-state))))))

(defn- ->write
  "The wire write for local `item` (a linked root goes into the server's My
  boards)."
  [{:keys [links section-id]} item]
  (let [w (wire/item->wire item)]
    (when (contains? links (:item-id item)) (aset w "parent-id" (str section-id)))
    ;; Uploads are /assets/<id> on the server (local.sync.assets).
    (aset w "data" (assets/to-server (aget w "data")))
    ;; What is pushed is what the library has: an edit here beats a delete there, so a
    ;; live item undeletes (a write that doesn't say so leaves a deletion: server/src/items.rs).
    (aset w "restore" (not (:deleted item)))
    w))

(defn- delete-write [{:keys [item-id type parent]}]
  #js {"item-id" (str item-id) "parent-id" parent "item-type" type "data" (transit/write {}) "title" "" "deleted" true})

(defn- local-parent
  "Where a remote item goes here: a linked root stays where it is in the
  library (or goes into My boards)."
  [db links ^js w]
  (let [id (rules/wire-id w)]
    (if (contains? links id)
      (let [w (js/Object.assign #js {} w)]
        (aset w "parent-id" (str (or (:parent-id (items/get-item db id)) library/folder-id)))
        w)
      w)))

(defn- conflict-title [db ^js w]
  (let [data (wire/decode-data (aget w "data"))
        text (or (:title data) (:name data) (some-> (:content data) str (subs 0 60)))]
    (str (or (not-empty (str text)) (str/capitalize (aget w "item-type"))))))

(defonce ^:private running (atom nil))

(defonce ^{:private true :doc "The live socket: {:socket :connection :key [server workspace-id] :attempt}."}
  live (atom {}))

(defn- push! [s writes]
  (reduce (fn [p batch]
            (.then p (fn [_] (sync-call! (cond-> #js {"workspace-id" (str (:workspace-id s)) "since" (:stag s)
                                                      "items" (into-array batch)}
                                           ;; Our socket then hears its own writes as ours.
                                           (:connection @live) (doto (aset "connection" (:connection @live))))))))
          (js/Promise.resolve nil)
          (partition-all batch-size writes)))

(defn- depth [db item]
  (loop [id (:parent-id item) n 0]
    (if (or (nil? id) (> n 64)) n (recur (:parent-id (items/get-item db id)) (inc n)))))

(defn- localize
  "Wire item `w` from `server` with its upload URLs as the library's."
  [^js w server]
  (let [copy (js/Object.assign #js {} w)]
    (aset copy "data" (assets/to-local (aget w "data") server))
    copy))

(defn- upload-files!
  "Uploads the files the items `push` refer to that the server doesn't have
  yet (by this sync's account). A promise of the ids now there; a file that
  fails is reported in the status and tried again next round."
  [s db push]
  (let [uploaded (set (:uploaded s))
        wanted (distinct (for [item push
                               id (assets/referenced (:data item))
                               :when (not (uploaded id))]
                           [id (or (linked-root db (:links s) (:item-id item)) (:item-id item))]))]
    (reduce (fn [p [id owner]]
              (.then p (fn [done]
                         (-> (assets/upload! id (:workspace-id s) owner)
                             (.then (fn [result] (cond-> done (#{:uploaded :missing} result) (conj id))))
                             (.catch (fn [e]
                                       (js/console.warn "Could not upload file" id e)
                                       (swap! status assoc :file-error
                                              (or (some-> (ex-data e) :body :message) (.-message e)))
                                       done))))))
            (js/Promise.resolve [])
            wanted)))

(defn- round!
  "One sync round (see the namespace doc). A promise."
  []
  (-> (ensure-state!)
      (.then
       (fn [s]
         (-> (sync-call! #js {"workspace-id" (str (:workspace-id s)) "since" (:stag s)})
             (.then
              (fn [^js body]
                (let [db @flow/app-db
                      links (:links s)
                      local (local-items db links)
                      pulled (map #(localize % (:server s)) (array-seq (aget body "items")))
                      remote (rules/ours pulled (into (set (keys (:base s))) (keys local)))
                      {to-apply :apply new-conflicts :conflicts :keys [push delete base]} (rules/plan s local remote)
                      stag (max (:stag s) (or (aget body "stag") 0))]
                  (-> (assets/download-all! (distinct (mapcat #(assets/referenced (wire/decode-data (aget % "data"))) to-apply)))
                      (.then (fn [_]
                               (when (seq to-apply)
                                 (flow/dispatch-sync ::realtime/apply-remote-items (into-array (map #(local-parent db links %) to-apply))))
                               (upload-files! s @flow/app-db push)))
                      (.then
                       (fn [uploaded]
                         (let [db @flow/app-db
                               writes (concat (map #(->write s %) (sort-by #(depth db %) push)) (map delete-write delete))
                               now (js/Date.now)
                               base (as-> base b
                                      (reduce (fn [b item]
                                                (assoc b (:item-id item)
                                                       {:sig (rules/local-signature item (contains? links (:item-id item)))
                                                        :type (name (:item-type item))
                                                        :parent (if (contains? links (:item-id item)) (str (:section-id s)) (str (:parent-id item)))}))
                                              b push)
                                      (apply dissoc b (map :item-id delete)))
                               conflicts (into (vec (:conflicts s))
                                               (for [{:keys [item-id remote]} new-conflicts]
                                                 {:item-id item-id :remote remote :at now
                                                  :board-id (linked-root db links item-id)
                                                  :title (conflict-title db remote)}))]
                           (-> (push! s writes)
                               (.then (fn [_]
                                        ;; The stag stays at the pull's: our writes come back next time and
                                        ;; match the base; anything that crossed them is merged then.
                                        (swap! sync-state #(when % (-> %
                                                                       (assoc :stag stag :base base :conflicts conflicts)
                                                                       (update :uploaded (fnil into []) uploaded))))
                                        (save!)
                                        {:applied (count to-apply) :pushed (count writes) :conflicts (count new-conflicts)
                                         :files (count uploaded)})))))))))))))))

(defn sync-now!
  "Runs a sync round now (or returns the one running). A promise."
  []
  (cond
    @running @running
    (not (remote/connected?)) (js/Promise.resolve nil)
    (windows/secondary?) (js/Promise.resolve nil)
    (empty? (:links @sync-state)) (js/Promise.resolve nil)
    :else
    (do (swap! status assoc :running? true :file-error nil)
        (reset! running
                (-> (round!)
                    (.then (fn [result]
                             (swap! status assoc :running? false :last-sync (js/Date.now) :error nil :offline? false
                                    :last-result result)
                             result))
                    (.catch (fn [e]
                              (let [{http-status :status code :code} (ex-data e)]
                                (swap! status assoc :running? false
                                       :offline? (or (nil? http-status) (= 0 http-status))
                                       :error (cond
                                                (or (nil? http-status) (= 0 http-status)) nil
                                                (= 401 http-status) "The server no longer accepts this app's sign-in. Sign in again."
                                                (= "forbidden" code) (str (.-message e) ". A board can sync with one workspace only: duplicate it to sync the copy.")
                                                :else (.-message e))))
                              nil))
                    (.finally #(reset! running nil)))))))

;; ---------------------------------------------------------------------------
;; Linking

(defn link!
  "Starts syncing the boards or folders `item-ids` with the server's My
  boards. A promise of the first round."
  [item-ids]
  (-> (ensure-state!)
      (.then (fn [_]
               (swap! sync-state update :links merge (into {} (map (fn [id] [id {:linked (js/Date.now)}])) item-ids))
               (save!)
               (sync-now!)))
      (.catch (fn [e]
                (js/console.warn "Could not start syncing" e)
                (swap! status assoc :running? false
                       :error (str "Could not start syncing: " (or (some-> (ex-data e) :body :message) (.-message e))))))))

(defn unlink!
  "Stops syncing `root-id` (both copies stay as they are)."
  [root-id]
  (let [ids (keys (linked-subtree @flow/app-db root-id))]
    (swap! sync-state (fn [s] (-> s
                                  (update :links dissoc root-id)
                                  (update :base #(apply dissoc % root-id ids)))))
    (save!)))

(defn forget!
  "Forgets everything about syncing (signing out)."
  []
  (reset! sync-state nil)
  (save!))

;; ---------------------------------------------------------------------------
;; Conflicts

(defn use-server-version!
  "Puts the server's version of a conflict's item back here (it then syncs
  as an ordinary change)."
  [{:keys [remote at item-id]}]
  (let [links (:links @sync-state)]
    (flow/dispatch-sync ::realtime/apply-remote-items #js [(local-parent @flow/app-db links remote)])
    ;; The server's version becomes the change to write.
    (swap! sync-state update :base dissoc item-id)
    (swap! sync-state update :conflicts (fn [cs] (vec (remove #(and (= item-id (:item-id %)) (= at (:at %))) cs))))
    (save!)
    (sync-now!)))

(defn dismiss-conflict! [{:keys [at item-id]}]
  (swap! sync-state update :conflicts (fn [cs] (vec (remove #(and (= item-id (:item-id %)) (= at (:at %))) cs))))
  (save!))

;; ---------------------------------------------------------------------------
;; Running

(defonce ^:private edit-timer (atom nil))

(defn- watch-edits!
  "A round shortly after local edits to linked boards."
  []
  (add-watch flow/app-db ::edits
             (fn [_ _ old new]
               (when (and (not (identical? (:items old) (:items new))) (seq (:links @sync-state)) (remote/connected?))
                 (js/clearTimeout @edit-timer)
                 (reset! edit-timer (js/setTimeout sync-now! 2000))))))

(defonce ^:private installed? (atom false))

(defn- live? [] (some-> ^js (:socket @live) .-readyState (= 1)))

(defonce ^:private live-timer (atom nil))

(defn- sync-soon! []
  (js/clearTimeout @live-timer)
  (reset! live-timer (js/setTimeout sync-now! 300)))

(defn- close-live! []
  (when-let [^js socket (:socket @live)]
    (reset! live {})
    (.close socket)))

(defn- watch-live!
  "Keeps a socket on the workspace's live sync (/api/events.sub, the token as
  the `bearer.<token>` WebSocket protocol) while boards are linked: another
  device's or person's commit starts a round at once."
  []
  (let [{:keys [server token workspace-id]} @remote/connection
        k [server workspace-id]
        wanted? (and token workspace-id (seq (:links @sync-state)) (not (:revoked? @remote/connection)))]
    (cond
      (not wanted?) (close-live!)
      (and (:socket @live) (= k (:key @live))) nil
      :else
      (do (close-live!)
          (let [url (str (str/replace server #"^http" "ws") "/api/events.sub?workspace-id=" workspace-id)
                socket (js/WebSocket. url #js ["boards" (str "bearer." token)])]
            (swap! live assoc :socket socket :key k)
            (set! (.-onopen socket) (fn [] (swap! live assoc :attempt 0) (sync-soon!)))
            (set! (.-onmessage socket)
                  (fn [^js e]
                    (let [^js msg (try (js/JSON.parse (.-data e)) (catch :default _ #js {}))]
                      (case (.-type msg)
                        "hello" (swap! live assoc :connection (.-connection msg))
                        "items" (when-not (= (.-origin msg) (:connection @live)) (sync-soon!))
                        "resync" (sync-soon!)
                        nil))))
            (set! (.-onclose socket)
                  (fn []
                    (when (identical? socket (:socket @live))
                      (let [attempt (inc (or (:attempt @live) 0))]
                        (reset! live {:attempt attempt})
                        (js/setTimeout watch-live! (min 60000 (* 1000 (js/Math.pow 2 (min attempt 6))))))))))))))

(defn live-connected?
  "Whether the live socket is open (for the dialog and tests)."
  []
  (boolean (live?)))

(defn install!
  "Reads the kept connection and sync state, and syncs: now, after edits,
  when the server's live socket says something changed (or, without it,
  every 15 s while the page is visible), and when the network comes back."
  []
  ;; Other desktop windows than the main one leave syncing to it (local.windows).
  (when-not (or @installed? (windows/secondary?))
    (reset! installed? true)
    (-> (js/Promise.all #js [(remote/load!) (load!)])
        (.then (fn [_]
                 (watch-edits!)
                 (add-watch remote/connection ::live (fn [_ _ _ _] (watch-live!)))
                 (add-watch sync-state ::live (fn [_ _ old new] (when (not= (:links old) (:links new)) (watch-live!))))
                 (js/setInterval #(when (and (= "visible" js/document.visibilityState) (not (live?))) (sync-now!)) 15000)
                 (js/setInterval #(when (live?) (.send ^js (:socket @live) "{\"type\":\"ping\"}")) 30000)
                 (.addEventListener js/window "online" (fn [] (watch-live!) (sync-now!)))
                 (watch-live!)
                 (sync-now!))))))
