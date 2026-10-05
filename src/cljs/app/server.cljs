(ns app.server
  "Booting against the Boards server (server mode, see app.api): who is
  logged in, their workspaces, which one is active, and its items. Also keeps
  the per-user client state the local library would persist (preferences,
  the selected board) in this browser."
  (:require [app.api :as api]
            [app.transit :as transit]
            [items.realtime.state :as realtime]
            [items.state.select]
            [local.library :as library]
            [uni.flow :as flow]))

(def ^:private workspace-key "boards.server.workspace")

(defn- storage-get [k] (try (js/localStorage.getItem k) (catch :default _ nil)))
(defn- storage-set! [k v] (try (js/localStorage.setItem k v) (catch :default _ nil)))

(defn- prefs-key [user-id] (str "boards.server.preferences." user-id))
(defn- selected-key [workspace-id] (str "boards.server.selected." workspace-id))

(defn client-workspace
  "A server workspace ({workspace-id name plan plan-status role}) as the
  client keeps it under the user's :workspaces."
  [index {:keys [role] :as ws}]
  (assoc ws
         :editor (not= "viewer" role)
         :admin (contains? #{"admin" "owner"} role)
         :guest false
         :added (js/Date. index)
         :plan-features library/plan-features
         :data {}))

(defn client-user [{:keys [workspaces] :as user}]
  (assoc user :workspaces (vec (map-indexed client-workspace workspaces))))

(defn- url-workspace-id
  "?workspace=<id> picks the workspace (after an invite or a switch); it is
  taken off the URL."
  []
  (let [params (js/URLSearchParams. js/location.search)
        id (.get params "workspace")]
    (when id
      (.delete params "workspace")
      (let [q (str params)]
        (js/history.replaceState nil "" (str js/location.pathname (when (seq q) (str "?" q)) js/location.hash))))
    (some-> id uuid)))

(defn- pick-workspace [workspaces]
  (let [ids (set (map :workspace-id workspaces))
        candidates [(url-workspace-id)
                    (:workspace-id @api/server-config)
                    (some-> (storage-get workspace-key) uuid)]]
    (or (some #(when (contains? ids %) %) candidates)
        (:workspace-id (first workspaces)))))

(defn switch-workspace!
  "Opens workspace `workspace-id` (reloading the app on it)."
  [workspace-id]
  (storage-set! workspace-key (str workspace-id))
  (js/location.assign (str "/?workspace=" workspace-id)))

(defn- ensure-workspace
  "The user, with a workspace created for them if they have none."
  [user]
  (if (seq (:workspaces user))
    (js/Promise.resolve user)
    (-> (api/call! "workspace.create" {:name (str (or (not-empty (:name user)) "My") "'s workspace")})
        (.then #(api/call! "account.get-user" {})))))

(defn load!
  "Resolves with what app.boot/boot-server needs, or rejects (a 401 has
  already gone to the login page)."
  []
  (-> (api/call! "account.get-user" {})
      (.then ensure-workspace)
      (.then (fn [user]
               (let [user (client-user user)
                     workspace-id (pick-workspace (:workspaces user))
                     workspace (some #(when (= workspace-id (:workspace-id %)) %) (:workspaces user))
                     access (if (:editor workspace) :readwrite :read)]
                 (storage-set! workspace-key (str workspace-id))
                 (-> (realtime/load-items workspace-id access)
                     (.then (fn [items]
                              (let [section (some #(when (= :section (:item-type %)) %) items)
                                    trash (some #(when (= :trash (:item-type %)) %) items)
                                    user (update user :workspaces
                                                 (fn [wss] (mapv #(cond-> %
                                                                    (= workspace-id (:workspace-id %))
                                                                    (assoc :private-section-id (:item-id section)
                                                                           :trash-id (:item-id trash)))
                                                                 wss)))]
                                {:user user
                                 :workspace-id workspace-id
                                 :items items
                                 :preferences (some-> (storage-get (prefs-key (:user-id user))) transit/read)
                                 :selected-id (some-> (storage-get (selected-key workspace-id)) uuid)})))))))))

(defn watch-client-state!
  "Keeps the user's preferences and the selected board in this browser."
  []
  (add-watch flow/app-db ::client-state
             (fn [_ _ old new]
               (when-not (identical? (get-in old [:user :data]) (get-in new [:user :data]))
                 (storage-set! (prefs-key (get-in new [:user :user-id]))
                               (transit/write (get-in new [:user :data]))))
               (let [selected (:items.state.select/selected-item-id new)]
                 (when (and selected (not= selected (:items.state.select/selected-item-id old)))
                   (storage-set! (selected-key (:active-workspace-id new)) (str selected)))))))
