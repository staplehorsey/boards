(ns local.library
  "The local, single-user library that replaces the original cloud account.

  There is one user, one workspace, a \"My boards\" section and a trash, all
  with fixed ids so saved documents stay valid across sessions. The whole
  library is persisted as one snapshot:

      {format 1, revision, selected, preferences, userData, data}

  where `data` and `userData` are transit-encoded item vectors. The snapshot
  is written to IndexedDB (debounced) with a localStorage recovery copy."
  (:require [app.transit :as transit]
            [items.state :as items]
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
   :disable-public-file-access-setting true :private-teams true})

(defn- workspace [preferences]
  {:workspace-id workspace-id :name "My boards" :editor true :private-section-id folder-id
   :trash-id trash-id :added (js/Date.) :guest false :plan-features plan-features :data {}})

(defn- local-user [preferences]
  {:user-id user-id :name "Local user" :email "local@localhost"
   :workspaces [(workspace preferences)] :data (or preferences {})})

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

(defn container? [item] (#{:file :folder} (:item-type item)))

;; ---------------------------------------------------------------------------
;; Snapshot

(defn- user-items [db]
  (mapcat (comp vals :items :woc) (vals (:user-items db))))

(defn snapshot
  "The persisted form of the library in `db`."
  [db revision]
  {:format 1
   :userData (transit/write (vec (user-items db)))
   :revision revision
   :selected (str (get-in db [:items.state.select/selected-item-id]))
   :preferences (transit/write (get-in db [:user :data] {}))
   :data (transit/write (vec (items/all-items db)))})

(defonce ^:private revision (atom 0))
(defonce ^:private ready? (atom false))
(defonce ^:private last-signature (atom nil))
(defonce ^:private pending (atom nil))
(defonce ^:private save-timer (atom nil))

(defn- flush-pending! []
  (when-let [doc @pending]
    (-> (browser-db/save-document doc)
        (.then (fn [] (when (identical? doc @pending) (reset! pending nil))
                 (js/window.dispatchEvent (js/CustomEvent. "local-save-ok"))))
        (.catch (fn [error] (js/window.dispatchEvent (js/CustomEvent. "local-save-error" #js {:detail (str error)})))))))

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

(defn watch-persistence! []
  (add-watch flow/app-db ::persist
             (fn [_ _ old new]
               (when (or (not= (:user-items old) (:user-items new))
                         (not= (:user old) (:user new))
                         (not= (:items old) (:items new))
                         (not= (:items.state.select/selected-item-id old) (:items.state.select/selected-item-id new)))
                 (persist! new))))
  (.addEventListener js/window "visibilitychange" #(when (= "hidden" js/document.visibilityState) (flush-pending!)))
  (.addEventListener js/window "pagehide" flush-pending!))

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

(defn- load-items
  "Adds saved items to db: containers first so children have somewhere to go."
  [db items]
  (let [containers (filter container? items)
        others (remove #(or (container? %) (= folder-id (:item-id %))) items)]
    (as-> db db
      (reduce items/init-items-parent db containers)
      (reduce items/upsert-item db containers)
      (reduce (fn [db item]
                (if (= :object (:item-type item))
                  (items/upsert-item db item)
                  (items/upsert-item-and-sync db item)))
              db others))))

(defn initial-db
  "Builds the library portion of the app-db from `saved` (a snapshot, or nil)."
  [db saved]
  (let [preferences (when saved (transit/read (.-preferences ^js saved)))]
    (cond-> (-> db
                (assoc :logged-in? true
                       :user (local-user preferences)
                       :active-workspace-id workspace-id)
                (items/upsert-item workspace-item)
                (items/upsert-item section-item)
                (items/init-items-parent section-item)
                (items/upsert-item trash-item)
                (items/init-items-parent trash-item))
      saved (load-items (transit/read (.-data saved))))))

(defn mark-ready! [saved]
  (reset! revision (revision-of saved))
  (reset! ready? true))
