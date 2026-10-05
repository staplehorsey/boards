(ns workspace.settings.state
  "Workspace settings with a server: members and invitations, teams,
  billing and custom domains of the active workspace, and creating,
  renaming, switching and leaving workspaces. Each action calls the
  original's service action (docs/SERVER.md, \"API\"): workspace.invite,
  workspace.list-members, workspace.update-member, team.*,
  workspace.checkout, account.create-customer-portal-session,
  workspace.create-domain, …"
  (:require [app.api :as api]
            [app.server :as server]
            [clojure.string :as str]
            [team.state.workspace-teams]
            [uni.flow :as flow]
            [workspace.state.get]
            [workspace.state.members]))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::open? :open? [::root])
(flow/reg-sub ::tab :tab [::root])
(flow/reg-sub ::get (fn [root k] (get root k)) [::root])

(defn- workspace-id [db] (flow/sub db :workspace.state.get/active-workspace-id))

(defn open-settings
  "Opens the settings on `tab` (:members :teams :billing :domains :general,
  or :create for a new workspace)."
  [db tab]
  (assoc db ::root {:open? true :tab (or tab :members)}))

(defn close-settings [db] (dissoc db ::root))
(defn set-tab [db tab] (-> db (assoc-in [::root :tab] tab) (update ::root dissoc :error :notice)))
(defn set-value [db k v] (assoc-in db [::root k] v))

(flow/reg-event ::open-settings open-settings)
(flow/reg-event ::close-settings close-settings)
(flow/reg-event ::set-tab set-tab)
(flow/reg-event ::set-value set-value)

(defn- error-message [reply]
  (or (some-> reply :body :message) (some-> reply :body :error) "Something went wrong."))

(defn- put! [k v] (flow/dispatch ::set-value k v))

(defn- call
  "Calls `action`; resolves with the body. Failures show in the settings."
  [action params]
  (put! :error nil)
  (-> (api/call! action params)
      (.catch (fn [reply]
                (put! :error (error-message reply))
                (throw (ex-info "failed" reply))))))

(defn- ignore [p] (.catch p (constantly nil)))

;; ---------------------------------------------------------------------------
;; Members and invitations

(defn load-members! []
  (let [w (workspace-id @flow/app-db)]
    (flow/dispatch :workspace.state.members/load-members w)
    (ignore (.then (call "workspace.list-members" {:workspace-id w}) #(put! :members %)))
    (when (flow/sub @flow/app-db :workspace.state.get/admin?)
      (-> (api/call! "workspace.get-pending-invitations" {:workspace-id w})
          (.then #(put! :invitations %))
          ignore))))

(defn invite! [email role]
  (when-not (str/blank? email)
    (-> (call "workspace.invite" {:workspace-id (workspace-id @flow/app-db) :email (str/trim email) :role role})
        (.then (fn [{:keys [invite-url]}]
                 (put! :invite {:email (str/trim email) :url invite-url})
                 (load-members!)))
        ignore)))

(defn revoke-invitation! [invitation-id]
  (-> (call "workspace.revoke-invitation" {:invitation-id invitation-id}) (.then load-members!) ignore))

(defn update-member! [user-id role]
  (-> (call "workspace.update-member" {:workspace-id (workspace-id @flow/app-db) :user-id user-id :role role})
      (.then load-members!) ignore))

(defn remove-member! [user-id]
  (-> (call "workspace.remove-member" {:workspace-id (workspace-id @flow/app-db) :user-id user-id})
      (.then load-members!) ignore))

;; ---------------------------------------------------------------------------
;; Teams

(defn load-teams! []
  (let [w (workspace-id @flow/app-db)]
    (flow/dispatch :team.state.workspace-teams/load-all-teams w)
    (ignore (.then (call "team.get-workspace-teams" {:workspace-id w}) #(put! :teams %)))))

(defn load-team! [team-id]
  (ignore (.then (call "team.get-team" {:team-id team-id})
                 #(flow/dispatch ::set-value :team %))))

(defn create-team! [name]
  (when-not (str/blank? name)
    (-> (call "team.create" {:workspace-id (workspace-id @flow/app-db) :name (str/trim name)})
        (.then (fn [{:keys [team-id]}] (load-teams!) (load-team! team-id)))
        ignore)))

(defn delete-team! [team-id]
  (-> (call "team.delete" {:team-id team-id}) (.then (fn [_] (put! :team nil) (load-teams!))) ignore))

(defn add-team-member! [team-id user-id]
  (-> (call "team.add-members" {:team-id team-id :user-ids [user-id]})
      (.then (fn [_] (load-team! team-id) (load-teams!))) ignore))

(defn remove-team-member! [team-id user-id]
  (-> (call "team.remove-member" {:team-id team-id :user-id user-id})
      (.then (fn [_] (load-team! team-id) (load-teams!))) ignore))

;; ---------------------------------------------------------------------------
;; Billing

(defn load-plan! []
  (ignore (.then (call "workspace.get-plan-info" {:workspace-id (workspace-id @flow/app-db)}) #(put! :plan %))))

(defn checkout! [plan]
  (-> (call "workspace.checkout" {:workspace-id (workspace-id @flow/app-db) :plan plan})
      (.then (fn [{:keys [url]}] (js/location.assign url)))
      ignore))

(defn manage-billing! []
  (-> (call "account.create-customer-portal-session" {:workspace-id (workspace-id @flow/app-db)})
      (.then (fn [{:keys [url]}] (js/location.assign url)))
      ignore))

;; ---------------------------------------------------------------------------
;; Domains

(defn load-domains! []
  (ignore (.then (call "workspace.get-domain-info" {:workspace-id (workspace-id @flow/app-db)}) #(put! :domains %))))

(defn add-domain! [domain kind]
  (when-not (str/blank? domain)
    (-> (call "workspace.create-domain" {:workspace-id (workspace-id @flow/app-db) :domain (str/trim domain) :kind kind})
        (.then (fn [_] (load-domains!)))
        ignore)))

(defn verify-domain! [domain]
  (-> (call "workspace.verify-domain" {:domain domain})
      (.then (fn [{:keys [verified]}]
               (put! :notice (if verified
                               (str domain " is verified.")
                               (str "The TXT record for " domain " wasn't found yet. DNS changes can take a while.")))
               (load-domains!)))
      ignore))

(defn delete-domain! [domain]
  (-> (call "workspace.delete-domain" {:domain domain}) (.then (fn [_] (load-domains!))) ignore))

;; ---------------------------------------------------------------------------
;; Workspaces

(defn create-workspace! [name]
  (when-not (str/blank? name)
    (-> (call "workspace.create" {:name (str/trim name)})
        (.then (fn [{:keys [workspace-id]}] (server/switch-workspace! workspace-id)))
        ignore)))

(defn rename-workspace! [name]
  (when-not (str/blank? name)
    (-> (call "workspace.update" {:workspace-id (workspace-id @flow/app-db) :name (str/trim name)})
        (.then (fn [_] (flow/dispatch ::workspace-renamed (str/trim name)) (put! :notice "Saved.")))
        ignore)))

(defn workspace-renamed
  "Shows the new name of the active workspace (the user's list and the
  workspace item)."
  [db name]
  (let [w (workspace-id db)]
    (-> db
        (update-in [:user :workspaces] (fn [wss] (mapv #(cond-> % (= w (:workspace-id %)) (assoc :name name)) wss))))))

(flow/reg-event ::workspace-renamed workspace-renamed)

(defn leave-workspace! [user-id]
  (-> (call "workspace.remove-member" {:workspace-id (workspace-id @flow/app-db) :user-id user-id})
      (.then (fn [_] (js/location.assign "/")))
      ignore))

(defn delete-workspace! []
  (-> (call "workspace.delete" {:workspace-id (workspace-id @flow/app-db)})
      (.then (fn [_] (js/location.assign "/")))
      ignore))
