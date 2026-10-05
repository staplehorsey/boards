(ns app.server
  "Booting against the Boards server (server mode, see app.api): who is
  logged in, their workspaces, which one is active, and its items. Also keeps
  the per-user client state the local library would persist (preferences,
  the selected board) in this browser."
  (:require [app.api :as api]
            [app.transit :as transit]
            [board.multiplayer.state]
            [items.realtime.state :as realtime]
            [items.state :as items]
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
         :plan-features (merge library/plan-features (:plan-features ws))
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

(defn- pick-workspace
  "The workspace to open: one asked for, the host's, the last one, or the
  first; never a suspended one (Platform admin) while another is open."
  [workspaces]
  (let [open (remove :suspended workspaces)
        workspaces (if (seq open) open workspaces)
        ids (set (map :workspace-id workspaces))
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

;; ---------------------------------------------------------------------------
;; Observation for tests (tests/server): window.__boards

(defn- texts
  "The text strings in an object's content."
  [x]
  (cond
    (map? x) (mapcat texts (vals x))
    (sequential? x) (mapcat #(if (string? %) [%] (texts %)) x)
    :else nil))

(defn install-test-hooks! []
  (set! js/window.__boards
        #js {:connected (fn [] (boolean (realtime/connected?)))
             :dropConnection realtime/drop-connection!
             :workspaceId (fn [] (str (:active-workspace-id @flow/app-db)))
             :selectedId (fn [] (str (:items.state.select/selected-item-id @flow/app-db)))
             :objects (fn []
                        (let [db @flow/app-db
                              board-id (:items.state.select/selected-item-id db)]
                          (clj->js (for [o (vals (get-in db [:items board-id :woc :items]))
                                         :when (= :object (:item-type o))]
                                     {:id (str (:item-id o))
                                      :type (some-> (get-in o [:data :object-type]) name)
                                      :text (apply str (texts (get-in o [:data :content])))
                                      :deleted (boolean (:deleted o))
                                      :rendered (some? (get-in o [:data :gfx]))
                                      :attachment (some-> (get-in o [:data :attachment]) (update :state name) (update :attachment-id str) clj->js)
                                      :rect (clj->js (get-in o [:data :rect]))}))))
             :tree (fn []
                     (clj->js (for [item (items/all-items @flow/app-db)
                                    :when (#{:folder :file :section} (:item-type item))]
                                {:id (str (:item-id item)) :type (name (:item-type item))
                                 :parent (str (:parent-id item))
                                 :title (or (get-in item [:data :title]) (get-in item [:data :name]))
                                 :removed (some? (get-in item [:data :removed]))})))
             :presence (fn []
                         (let [db @flow/app-db]
                           (clj->js (for [[board users] (:board.multiplayer.state/mp db)
                                          [connection {:keys [name pos selection]}] users]
                                      {:board (str board) :connection connection :name name :pos pos
                                       :selection (map str selection)}))))}))
