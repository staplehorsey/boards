(ns local.library
  "The local, single-user library that replaces the original cloud account.

  There is one user, one workspace, a \"My boards\" section and a trash, all
  with fixed ids so saved documents stay valid across sessions. The whole
  library is persisted as one snapshot:

      {format 1, revision, selected, preferences, userData, data}

  where `data` and `userData` are transit-encoded item vectors. The snapshot
  is written to IndexedDB (debounced) with a localStorage recovery copy."
  (:require [app.transit :as transit]
            [items.model]
            [items.state :as items]
            [items.state.select]
            [local.browser-db :as browser-db]
            [uni.flow :as flow]))

(def user-id #uuid "11111111-1111-4111-8111-111111111111")
(def workspace-id #uuid "22222222-2222-4222-8222-222222222222")
(def folder-id #uuid "33333333-3333-4333-8333-333333333333")
(def trash-id #uuid "44444444-4444-4444-8444-444444444444")
(def storage-key "boards.document.v1")

(def ^:private unlimited ##Inf)

(def plan-features
  "The original workspace capability definitions, enabled locally, with a
  64 MiB upload cap."
  {:saml-session-expiry true :attachment-storage-limit 1048576 :task-limit unlimited :viewers true
   :advanced-export true :share-with-password true :allow-scim true :pending-guest-invite-limit unlimited
   :workspace-limit unlimited :team-limit unlimited :editor-guests-in-drafts true :ai-credit-limit 10000
   :user-offboarding true :time-machine-history-limit unlimited :non-admins true :editable-themes true
   :allow-saml true :editor-public-files true :template-limit unlimited :shared-boards-limit unlimited
   :item-limit unlimited :attachment-size-limit 64 :admin-only-default-theme-edit true :domain-lockdown true
   :disable-public-file-access-setting true :private-teams true
   ;; Notes in boards (the cards of the notes mode, which a template falls back to
   ;; when it has no tasks) and compound sequence diagram objects: workspace
   ;; features of the original, enabled here.
   :notes-in-boards true :sequence-diagram-objects true
   ;; The original's development feature :multipage: a board's Add page makes it a tabbed folder
   ;; (multipage.state). The reference build has it off.
   :multipage true})

(defn- workspace []
  {:workspace-id workspace-id :name "My boards" :editor true :private-section-id folder-id
   :trash-id trash-id :added (js/Date.) :guest false :plan-features plan-features :data {}})

(defn- local-user [preferences]
  {:user-id user-id :name "Local user" :email "local@localhost"
   :workspaces [(workspace)] :data (or preferences {})})

(def workspace-item
  {:item-id workspace-id :workspace-id workspace-id :item-type :workspace :stag 0
   :access :readwrite :owned? true :data {:name "My boards"}})

(def section-item
  {:workspace-id workspace-id :owned? true :item-id folder-id :parent-id workspace-id :item-type :section
   :stag 0 :access :readwrite
   :data {:name "My boards" :policy {:workspace-id workspace-id :owner {:user-id user-id}}}})

(def trash-item
  {:item-id trash-id :parent-id workspace-id :workspace-id workspace-id :item-type :trash :stag 0
   :access :readwrite :data {}})

;; ---------------------------------------------------------------------------
;; Snapshot

(defn- user-items [db]
  (mapcat (comp vals :items :woc) (vals (:user-items db))))

(defn- board-subtree
  "Items to keep when exporting one board: the board, its descendants, its
  ancestors, and the My boards section."
  [items board-id]
  (let [by-id (into {} (map (juxt :item-id identity)) items)
        descendants (loop [keep #{board-id}]
                      (let [more (into keep (keep (fn [{:keys [item-id parent-id]}] (when (keep parent-id) item-id))) items)]
                        (if (= more keep) keep (recur more))))
        ancestors (take-while some? (iterate #(:parent-id (by-id %)) (:parent-id (by-id board-id))))]
    (-> descendants (into (filter by-id ancestors)) (conj folder-id))))

(defn snapshot
  "The persisted form of the library in `db`; with `board-id`, only that
  board (for single-board backups)."
  ([db revision] (snapshot db revision nil))
  ([db revision board-id]
   (let [all (items/all-items db)
         keep (when board-id (board-subtree all board-id))
         items (if keep (filter #(keep (:item-id %)) all) all)
         user-items (cond->> (user-items db)
                      keep (filter #(or (keep (:item-id %)) (= workspace-id (:item-id %)))))]
     {:format 1
      :userData (transit/write (vec user-items))
      :revision revision
      :selected (str (or board-id (get-in db [:items.state.select/selected-item-id])))
      :preferences (transit/write (get-in db [:user :data] {}))
      :data (transit/write (mapv items.model/persisted items))})))

(defn validate-snapshot!
  "Throws unless `doc` (a JS object) is a library snapshot this app can open."
  [^js doc]
  (when-not (and doc (= 1 (.-format doc)) (string? (.-data doc)))
    (throw (js/Error. "Invalid backup document")))
  (let [items (transit/read (.-data doc))]
    (when (or (empty? items) (some #(not (and (:item-id %) (:item-type %))) items))
      (throw (js/Error. "Invalid backup items")))
    (when-not (some #(and (= (str (:item-id %)) (.-selected doc))
                          (or (= :board (get-in % [:data :file-type])) (#{:folder :multipage :section :trash} (:item-type %))))
                    items)
      (throw (js/Error. "Selected board is missing")))
    true))

(defonce ^:private revision (atom 0))
(defonce ^:private ready? (atom false))
(defonce ^:private last-signature (atom nil))
(defonce ^:private pending (atom nil))
(defonce ^:private save-timer (atom nil))

(defonce ^:private flushing (atom nil))

(defn flush!
  "Saves pending snapshots to IndexedDB; resolves when none are pending (or a save failed)."
  []
  (or @flushing
      (reset! flushing
              (-> (js/Promise.
                   (fn [resolve]
                     (letfn [(step []
                               (if-let [doc @pending]
                                 (-> (browser-db/save-document doc)
                                     (.then (fn []
                                              (when (identical? doc @pending) (reset! pending nil))
                                              (when-not @pending (js/window.dispatchEvent (js/CustomEvent. "local-save-ok")))
                                              (step)))
                                     (.catch (fn [error]
                                               (js/window.dispatchEvent (js/CustomEvent. "local-save-error" #js {:detail (str error)}))
                                               (resolve nil))))
                                 (resolve nil)))]
                       (step))))
                  (.finally #(reset! flushing nil))))))

(declare persist-timer)
(defn pending? [] (or (some? @pending) (some? @persist-timer)))
(defn current-revision [] @revision)
(defn- flush-pending! [] (flush!))

(defn persist!
  "Saves `db` if its library content changed since the last save."
  [db]
  (when @ready?
    (let [doc (snapshot db 0)
          signature [(:selected doc) (:preferences doc) (:data doc) (:userData doc)]]
      (when (not= signature @last-signature)
        (reset! last-signature signature)
        (let [doc (clj->js (assoc doc :revision (swap! revision #(max (js/Date.now) (inc %)))))]
          (try (js/localStorage.setItem storage-key (js/JSON.stringify doc))
               (catch :default _)) ; IndexedDB saves continue if the recovery copy is full.
          (reset! pending doc)
          (js/window.dispatchEvent (js/CustomEvent. "local-save-pending"))
          (js/clearTimeout @save-timer)
          (reset! save-timer (js/setTimeout flush-pending! 250)))))))

(defonce ^:private persist-timer (atom nil))
(defonce ^:private dirty-since (atom nil))

(def ^:private quiet-ms 300)
(def ^:private longest-wait-ms 3000)

(defonce ^:private pointer-down? (atom false))

(defn- persist-now! []
  (js/clearTimeout @persist-timer)
  (reset! persist-timer nil)
  (if (and @pointer-down? (< (- (js/Date.now) (or @dirty-since 0)) 15000))
    ;; A drag or a pan is under way: the snapshot waits for it (15 s at most).
    (reset! persist-timer (js/setTimeout persist-now! quiet-ms))
    (do (reset! dirty-since nil)
        (persist! @flow/app-db))))

(defn- schedule-persist!
  "Saves once changes have stopped for a moment (or three seconds after the
  first of a run of them): turning the whole library into a snapshot takes
  time that dragging, panning and typing should not pay at every step."
  []
  (js/clearTimeout @persist-timer)
  (let [now (js/Date.now)
        since (or @dirty-since (reset! dirty-since now))]
    (reset! persist-timer (js/setTimeout persist-now! (if (> (- now since) longest-wait-ms) 0 quiet-ms)))))

(defn- persist-and-flush!
  "Leaving the page: whatever waits is saved at once, pointer or not."
  []
  (when @persist-timer
    (js/clearTimeout @persist-timer)
    (reset! persist-timer nil)
    (reset! dirty-since nil)
    (persist! @flow/app-db))
  (flush-pending!))

(defn watch-persistence! []
  (add-watch flow/app-db ::persist
             (fn [_ _ old new]
               (when (or (not= (:user-items old) (:user-items new))
                         (not= (:user old) (:user new))
                         (not= (:items old) (:items new))
                         (not= (:items.state.select/selected-item-id old) (:items.state.select/selected-item-id new)))
                 (schedule-persist!))))
  (.addEventListener js/window "visibilitychange" #(when (= "hidden" js/document.visibilityState) (persist-and-flush!)))
  (.addEventListener js/window "pagehide" persist-and-flush!)
  (doseq [[type down?] [["pointerdown" true] ["pointerup" false] ["pointercancel" false]]]
    (.addEventListener js/window type #(reset! pointer-down? down?) true))
  (.addEventListener js/window "online" flush-pending!))

;; ---------------------------------------------------------------------------
;; Loading

(defn- revision-of [^js doc] (or (when doc (.-revision doc)) 0))

(defn load-initial-snapshot
  "Resolves with the newest saved library: the IndexedDB copy or the
  localStorage recovery copy, whichever has the higher revision."
  []
  (let [local-copy (try (let [copy (some-> (js/localStorage.getItem storage-key) js/JSON.parse)]
                          (when (browser-db/valid-document? copy) copy))
                        (catch :default _ nil))]
    (-> (browser-db/get-value "state" "document")
        (.then (fn [stored]
                 (let [newest (if (> (revision-of local-copy) (revision-of stored)) local-copy stored)]
                   (if newest
                     (-> (browser-db/save-document newest) (.then (constantly newest)))
                     nil)))))))

(defn read-snapshot
  "Decodes a saved snapshot into {:items :user-data :preferences :selected}."
  [^js saved]
  {:items (transit/read (.-data saved))
   :user-data (some-> (.-userData saved) transit/read)
   :preferences (some-> (.-preferences saved) transit/read)
   :selected (not-empty (.-selected saved))})

(defn initial-db
  "The fixed library structure: the local user, workspace, My boards section and trash."
  [db preferences]
  (-> db
      (assoc :logged-in? true
             :user (local-user preferences)
             :active-workspace-id workspace-id)
      (items/upsert-item workspace-item)
      (items/upsert-item section-item)
      (items/init-items-parent section-item)
      (items/upsert-item trash-item)
      (items/init-items-parent trash-item)))

(defn mark-ready! [saved]
  (reset! revision (revision-of saved))
  (reset! ready? true))
