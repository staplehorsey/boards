(ns workspace.settings.state
  "Workspace settings with a server: members and invitations, teams,
  billing and custom domains of the active workspace, and creating,
  renaming, switching and leaving workspaces. Each action calls the
  original's service action (docs/SERVER.md, \"API\"): workspace.invite,
  workspace.list-members, workspace.update-member, team.*,
  workspace.checkout, account.create-customer-portal-session,
  workspace.create-domain, …"
  (:require [account.state.user]
            [app.api :as api]
            [items.state]
            [items.url]
            [red.router]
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

;; The settings are a page of their own at /settings/<tab>, as the original's
;; settings routes are (settings.routes/->people-with-workspace-key and the
;; rest, one root view each); a link to one opens it.
(defmethod red.router/go-route :settings.routes/->settings [db [_ {:keys [tab]}]]
  (open-settings db (keyword (or (not-empty tab) "members"))))

(defn start
  "Opens the settings when the app starts at a /settings/<tab> URL."
  [db]
  (let [route (red.router/url->route js/location.pathname)]
    (cond-> db
      (= :settings.routes/->settings (first route)) (flow/dispatch-next :red.router/go route))))

(flow/reg-event ::start start)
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

(declare load-role-requests!)

(defn load-members! []
  (let [w (workspace-id @flow/app-db)]
    (flow/dispatch :workspace.state.members/load-members w)
    (ignore (.then (call "workspace.list-members" {:workspace-id w}) #(put! :members %)))
    ;; Admins see every pending invitation; editors who may invite, their own.
    (when (flow/sub @flow/app-db :workspace.state.get/can-invite?)
      (-> (api/call! "workspace.get-pending-invitations" {:workspace-id w})
          (.then #(put! :invitations %))
          ignore))
    (when (flow/sub @flow/app-db :workspace.state.get/admin?)
      (load-role-requests!))))

(defn load-role-requests!
  "Reads the viewers' requests for editor access (admins)."
  []
  (when (flow/sub @flow/app-db :workspace.state.get/admin?)
    (-> (api/call! "workspace.list-role-requests" {:workspace-id (workspace-id @flow/app-db)})
        (.then #(put! :role-requests %))
        ignore)))

(defn resolve-role-request!
  "Approves (makes the viewer an editor) or denies the request of `user-id`."
  [user-id approve?]
  (-> (call "workspace.resolve-role-request" {:workspace-id (workspace-id @flow/app-db) :user-id user-id :approve approve?})
      (.then (fn [_] (load-role-requests!) (load-members!)))
      ignore))

(defn invite! [email role]
  (when-not (str/blank? email)
    (-> (call "workspace.invite" {:workspace-id (workspace-id @flow/app-db) :email (str/trim email) :role role})
        (.then (fn [{:keys [invite-url emailed]}]
                 (put! :invite {:email (str/trim email) :url invite-url :emailed? emailed})
                 (load-members!)))
        ignore)))

(defn revoke-invitation! [invitation-id]
  (-> (call "workspace.revoke-invitation" {:invitation-id invitation-id}) (.then load-members!) ignore))

(defn resend-invitation!
  "A new link for a pending (or expired) invitation, emailed again.
  Original: \"Invite resent\" (guests.resend-invite for item invitations)."
  [{:keys [invitation-id email]}]
  (-> (call "workspace.resend-invitation" {:invitation-id invitation-id})
      (.then (fn [{:keys [invite-url emailed]}]
               (put! :invite {:email email :url invite-url :resent? true :emailed? emailed})
               (put! :notice "Invite resent")
               (load-members!)))
      ignore))

(defn update-member! [user-id role]
  (-> (call "workspace.update-member" {:workspace-id (workspace-id @flow/app-db) :user-id user-id :role role})
      (.then load-members!) ignore))

(defn remove-member!
  "With the workspace's offboarding folder on, `delay` says when the member's
  private files move there: move-now, move-later (72 hours) or leave-files.
  Original: gUb."
  [user-id & [delay]]
  (put! :removing nil)
  (-> (call "workspace.remove-member" (cond-> {:workspace-id (workspace-id @flow/app-db) :user-id user-id}
                                        delay (assoc :offboarding-delay delay)))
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

(defn create-team!
  "Makes a team (private: only its members see its section and what is in it)."
  [name private?]
  (when-not (str/blank? name)
    (-> (call "team.create" {:workspace-id (workspace-id @flow/app-db) :name (str/trim name) :private? (boolean private?)})
        (.then (fn [{:keys [team-id]}] (load-teams!) (load-team! team-id)))
        ignore)))

(defn update-team!
  "Changes team `team-id`: any of :name, :icon, :color and :private?."
  [team-id changes]
  (-> (call "team.update" (assoc changes :team-id team-id))
      (.then (fn [_] (load-team! team-id) (load-teams!)))
      ignore))

(defn delete-team! [team-id]
  (-> (call "team.delete" {:team-id team-id}) (.then (fn [_] (put! :team nil) (load-teams!))) ignore))

(defn add-team-member! [team-id user-id]
  (-> (call "team.add-members" {:team-id team-id :user-ids [user-id]})
      (.then (fn [_] (load-team! team-id) (load-teams!))) ignore))

(defn update-team-member!
  "Changes a member's role in the team: admin, member (editor) or viewer."
  [team-id user-id role]
  (-> (call "team.update-member" {:team-id team-id :user-id user-id :role role})
      (.then (fn [_] (load-team! team-id))) ignore))

(defn join-team! [team-id]
  (-> (call "team.join" {:team-id team-id}) (.then (fn [_] (load-teams!) (load-team! team-id))) ignore))

(defn leave-team!
  "Leaves the team (the original's Leave team: team.remove-member of oneself)."
  [team-id]
  (put! :team-error nil)
  (-> (api/call! "team.remove-member" {:team-id team-id :user-id (flow/sub @flow/app-db :account.state.user/user-id)})
      (.then (fn [_] (load-teams!) (load-team! team-id)))
      (.catch (fn [reply] (put! :team-error (error-message reply))))))

(defn open-team!
  "Opens the team: its home board or doc when it has one, else its section."
  [{:keys [home-item-id section-id]}]
  (let [db @flow/app-db]
    (when-let [item (items.state/get-item db (or home-item-id section-id))]
      (flow/dispatch :red.router/go (flow/sub db :items.url/labeled-route item))))
  (flow/dispatch ::close-settings))

(defn remove-team-member! [team-id user-id]
  (-> (call "team.remove-member" {:team-id team-id :user-id user-id})
      (.then (fn [_] (load-team! team-id) (load-teams!))) ignore))

;; ---------------------------------------------------------------------------
;; Billing

(defn load-billing-info!
  "The subscription and the prices (owners and admins, billing on).
  Original: workspace.state.sub (get-billing-info)."
  []
  (ignore (.then (call "workspace.get-billing-info" {:workspace-id (workspace-id @flow/app-db)}) #(put! :billing-info %))))

(defn load-plan! []
  (ignore (.then (call "workspace.get-plan-info" {:workspace-id (workspace-id @flow/app-db)})
                 (fn [info]
                   (put! :plan info)
                   (when (and (:billing info) (flow/sub @flow/app-db :workspace.state.get/admin?))
                     (load-billing-info!))))))

(defn checkout! [plan & [_interval]]
  (-> (call "workspace.checkout" {:workspace-id (workspace-id @flow/app-db) :plan plan})
      (.then (fn [{:keys [url]}] (js/location.assign url)))
      ignore))

(defn preview-plan!
  "What switching to `plan` paid every `interval` would do: the summary shown
  before confirming. Original: Crc (workspace.preview-plan)."
  [plan interval]
  (put! :plan-preview {:loading? true :plan plan :interval interval})
  (-> (call "workspace.preview-plan" {:workspace-id (workspace-id @flow/app-db) :plan plan :interval interval})
      (.then #(put! :plan-preview %))
      (.catch (fn [_] (put! :plan-preview nil)))))

(defn close-preview! [] (put! :plan-preview nil))

(defn- after-change! [notice]
  (put! :plan-preview nil)
  (put! :cancel-confirm? false)
  (put! :notice notice)
  (load-plan!))

(defn switch-plan!
  "An upgrade now (confirm-switch-plan) or a downgrade at the period's end
  (downgrade-subscription). Original: Irc/Grc and Jrc."
  [{when* :when :keys [plan interval]}]
  (put! :billing-busy? true)
  (-> (call (if (= "now" when*) "workspace.confirm-switch-plan" "workspace.downgrade-subscription")
            {:workspace-id (workspace-id @flow/app-db) :plan plan :interval interval})
      (.then (fn [_] (after-change! (if (= "now" when*) "Your plan was changed." "Your plan changes at the end of the period."))))
      (.finally #(put! :billing-busy? false))
      ignore))

(defn set-seat-packs!
  "Team's 10-seat packs: more now, prorated; fewer at the renewal."
  [packs]
  (-> (call "workspace.set-seat-packs" {:workspace-id (workspace-id @flow/app-db) :packs packs})
      (.then (fn [{:keys [from]}] (after-change! (if from "The seats change at the renewal." "10 more seats are yours."))))
      ignore))

(defn set-storage-blocks!
  "Extra storage, in blocks of 100 GB, billed with the plan."
  [blocks]
  (-> (call "workspace.set-storage-blocks" {:workspace-id (workspace-id @flow/app-db) :blocks blocks})
      (.then (fn [_] (after-change! "Storage changed.")))
      ignore))

(defn buy-ai-credits!
  "Checkout for `packs` × 100 AI credits."
  [packs]
  (-> (call "workspace.buy-ai-credits" {:workspace-id (workspace-id @flow/app-db) :packs packs})
      (.then (fn [{:keys [url]}] (js/location.assign url)))
      ignore))

(defn cancel-downgrade!
  "Original: Krc."
  []
  (-> (call "workspace.cancel-downgrade" {:workspace-id (workspace-id @flow/app-db)})
      (.then (fn [_] (after-change! "The plan change was cancelled.")))
      ignore))

(defn cancel-subscription!
  "At the period's end. Original: workspace.cancel."
  []
  (put! :billing-busy? true)
  (-> (call "workspace.cancel" {:workspace-id (workspace-id @flow/app-db)})
      (.then (fn [_] (after-change! "The subscription ends at the end of the period.")))
      (.finally #(put! :billing-busy? false))
      ignore))

(defn resume-subscription!
  "Original: Nrc (workspace.resume)."
  []
  (-> (call "workspace.resume" {:workspace-id (workspace-id @flow/app-db)})
      (.then (fn [_] (after-change! "The subscription continues.")))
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

;; ---------------------------------------------------------------------------
;; Unsupported actions

(defn unsupported?
  "Whether a failed call means the server doesn't have the action (yet)."
  [reply]
  (or (= 501 (:status reply)) (= "unknown-action" (some-> reply :body :error))))

(def not-yet "This server doesn't offer this yet.")

;; ---------------------------------------------------------------------------
;; Sign-in
;;
;; workspace.get-sign-in / workspace.update-sign-in (docs/SERVER.md,
;; "Sign-in settings"). The shape used here:
;; {password? bool, require-2fa? bool, redirect-uri, kinds [...],
;;  providers [{provider "google"|"microsoft"|"oidc"|"saml", enabled? bool,
;;              client-id, client-secret, issuer, metadata-url}]}
;; The server configures its built-in accounts (or Zitadel) from it.

(defn load-sign-in! []
  (put! :sign-in-unsupported? false)
  (-> (api/call! "workspace.get-sign-in" {:workspace-id (workspace-id @flow/app-db)})
      (.then #(put! :sign-in %))
      (.catch (fn [reply]
                (if (unsupported? reply)
                  (put! :sign-in-unsupported? true)
                  (put! :error (error-message reply)))))))

(defn update-sign-in! [changes]
  (-> (call "workspace.update-sign-in" (assoc changes :workspace-id (workspace-id @flow/app-db)))
      (.then (fn [_] (put! :notice "Sign-in settings saved.") (load-sign-in!)))
      ignore))

;; ---------------------------------------------------------------------------
;; Developers: API tokens for agents and scripts, and the MCP endpoint

(defn load-tokens! []
  (ignore (.then (call "account.list-api-tokens" {}) #(put! :tokens %))))

(defn create-token! [name]
  (-> (call "account.create-api-token" {:name (if (str/blank? name) "API token" (str/trim name))
                                        :workspace-id (workspace-id @flow/app-db)})
      (.then (fn [{:keys [token]}] (put! :new-token token) (load-tokens!)))
      ignore))

(defn revoke-token! [token-id]
  (-> (call "account.revoke-api-token" {:token-id token-id}) (.then (fn [_] (load-tokens!))) ignore))

;; ---------------------------------------------------------------------------
;; Export & import (.boards files, docs/EDITIONS.md "Portability")
;;
;; workspace.export {workspace-id} answers the .boards file itself (or {url}
;; to download it from); workspace.import takes the file as the request body
;; (POST /api/workspace.import?workspace-id=…). Imported items then arrive
;; over live sync like any other change (docs/SERVER.md).

(defn- download! [blob filename]
  (let [url (js/URL.createObjectURL blob)
        a (js/document.createElement "a")]
    (set! (.-href a) url)
    (set! (.-download a) filename)
    (.appendChild js/document.body a)
    (.click a)
    (.remove a)
    (js/setTimeout #(js/URL.revokeObjectURL url) 10000)))

(defn- failed! [^js res fallback]
  (put! :notice nil)
  (if (#{404 405 501} (.-status res))
    (put! :error not-yet)
    (-> (.json res)
        (.then #(put! :error (or (.-message %) fallback)))
        (.catch #(put! :error fallback)))))

(defn export! []
  (let [db @flow/app-db
        w (workspace-id db)
        name (or (:name (flow/sub db :workspace.state.get/active-workspace)) "workspace")]
    (put! :error nil)
    (put! :notice "Preparing the export…")
    (-> (js/fetch "/api/workspace.export"
                  #js {:method "POST" :credentials "same-origin"
                       :headers #js {"content-type" "application/json"}
                       :body (js/JSON.stringify #js {:params #js {"workspace-id" (str w)}})})
        (.then (fn [^js res]
                 (let [json? (some-> (.. res -headers (get "content-type")) (str/includes? "json"))]
                   (cond
                     (not (.-ok res)) (failed! res "The export failed.")
                     json? (.then (.json res) (fn [^js body]
                                                (put! :notice nil)
                                                (when-let [url (.-url body)] (js/location.assign url))))
                     :else (.then (.blob res) (fn [blob]
                                                (put! :notice "Exported.")
                                                (download! blob (str name ".boards"))))))))
        (.catch (fn [e] (put! :notice nil) (put! :error (str e)))))))

(defn import! [^js file]
  (when file
    (put! :error nil)
    (put! :notice (str "Importing " (.-name file) "…"))
    (-> (js/fetch (str "/api/workspace.import?workspace-id=" (workspace-id @flow/app-db))
                  #js {:method "POST" :credentials "same-origin"
                       :headers #js {"content-type" "application/zip"}
                       :body file})
        (.then (fn [^js res]
                 (if (.-ok res)
                   (put! :notice (str "Imported " (.-name file) "."))
                   (failed! res "The import failed."))))
        (.catch (fn [e] (put! :notice nil) (put! :error (str e)))))))
