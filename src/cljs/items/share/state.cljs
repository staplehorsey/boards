(ns items.share.state
  "Sharing a board or folder with a person (by email), a team of the
  workspace, or anyone with a link, as an editor or a viewer; and the items
  shared with the user. Original: items.share.state (show-share-menu, the
  share service) over the server's items.share, items.list-shares,
  items.unshare and items.list-shared-with-me (docs/SERVER.md).
  The local app shares nothing: there is nobody to share with."
  (:require [app.api :as api]
            [app.root.state :as root]
            [items.state :as items]
            [team.state.workspace-teams]
            [uni.flow :as flow]))

(def modal-id ::share-dialog)

(declare load-access-requests)

;; ---------------------------------------------------------------------------
;; The shares of an item

(flow/reg-sub ::shares (fn [db item-id] (get-in db [::shares item-id])))
(flow/reg-sub ::error (fn [db] (::error db)))
;; The URL of the link share made last (the server keeps only its hash).
(flow/reg-sub ::new-link (fn [db] (::new-link db)))
(flow/reg-sub ::busy? (fn [db] (boolean (::busy? db))))

(defn- message-of [e] (or (some-> e :body :message) "Something went wrong"))

(defn load-shares [db item-id]
  (-> (api/service! "items.list-shares" {:item-id item-id})
      (.then #(flow/dispatch ::shares-loaded item-id %))
      (.catch #(flow/dispatch ::failed (message-of %))))
  db)

(flow/reg-event ::load-shares load-shares)
(flow/reg-event ::shares-loaded (fn [db item-id shares] (assoc-in db [::shares item-id] (vec shares))))
(flow/reg-event ::failed (fn [db message] (-> db (assoc ::error message) (dissoc ::busy?))))

(declare load-link-access)

(defn show-share-menu
  "Opens the Share dialog of item `item-id`, on `:initial-tab` (:share, or
  :embed for a board). Original: show-share-menu."
  [db item-id & [{:keys [initial-tab]}]]
  (-> (dissoc db ::error ::new-link)
      (root/set-modal-view modal-id {:item-id item-id :initial-tab initial-tab})
      (load-shares item-id)
      (load-link-access)
      (load-access-requests item-id)))

(flow/reg-event ::show-share-menu show-share-menu)

(defn- share!
  "Calls the share service `action`, then reads the item's shares again."
  [db item-id action params & {:keys [on-success]}]
  (-> (api/service! action params)
      (.then (fn [body]
               (flow/dispatch ::done)
               (when on-success (on-success body))
               (flow/dispatch ::load-shares item-id)))
      (.catch #(flow/dispatch ::failed (message-of %))))
  (-> db (dissoc ::error) (assoc ::busy? true)))

(flow/reg-event ::done (fn [db] (dissoc db ::busy?)))

(flow/reg-event ::share-with-person
                (fn [db item-id email role]
                  (share! db item-id "items.share" {:item-id item-id :email email :role role})))

(flow/reg-event ::share-with-team
                (fn [db item-id team-id role]
                  (share! db item-id "items.share" {:item-id item-id :team-id team-id :role role})))

(flow/reg-event ::create-link
                ;; A link may have a password (items.share's `password`): people enter it once.
                (fn [db item-id role & [password]]
                  (share! db item-id "items.share" (cond-> {:item-id item-id :role role}
                                                    (seq password) (assoc :password password))
                          :on-success #(flow/dispatch ::link-made (:url %)))))

;; Puts a password on a link share, or (without one) takes it off. Original: the share
;; menu's password field (the :share-with-password plan feature).
(flow/reg-event ::set-share-password
                (fn [db item-id share-id password]
                  (share! db item-id "items.set-share-password"
                          (cond-> {:share-id share-id} (seq password) (assoc :password password)))))

(flow/reg-event ::link-made (fn [db url] (assoc db ::new-link url)))

;; Whether people who aren't signed in get the link's access (comments, edits)
;; or only view. Original: "Allow anonymous comments" (:allow-visitor-updates).
(flow/reg-event ::set-share-anonymous
                (fn [db item-id share-id allow?]
                  (share! db item-id "items.set-share-anonymous" {:share-id share-id :allow allow?})))

(flow/reg-event ::unshare
                (fn [db item-id share-id]
                  (share! db item-id "items.unshare" {:share-id share-id})))

;; ---------------------------------------------------------------------------
;; Shared with the user

(flow/reg-sub ::shared-with-me (fn [db] (::shared-with-me db)))

(defn load-shared-with-me
  "Reads the boards and folders shared with the user, outside their own
  workspaces (items.list-shared-with-me)."
  [db]
  (-> (api/service! "items.list-shared-with-me" {})
      (.then #(flow/dispatch ::shared-loaded %))
      (.catch (fn [_] nil)))
  db)

(flow/reg-event ::load-shared-with-me load-shared-with-me)
(flow/reg-event ::shared-loaded (fn [db items] (assoc db ::shared-with-me (vec items))))

;; ---------------------------------------------------------------------------
;; Requests for access to the item (items.request-access), answered by its editors

(flow/reg-sub ::access-requests (fn [db item-id] (get-in db [::access-requests item-id])))

(defn load-access-requests [db item-id]
  (-> (api/service! "items.list-access-requests" {:item-id item-id})
      (.then #(flow/dispatch ::access-requests-loaded item-id %))
      (.catch (fn [_] nil)))
  db)

(flow/reg-event ::load-access-requests load-access-requests)
(flow/reg-event ::access-requests-loaded (fn [db item-id requests] (assoc-in db [::access-requests item-id] (vec requests))))

(flow/reg-event ::resolve-access-request
                ;; Approving shares the item with the person, as a viewer or an editor.
                (fn [db item-id request-id approve? role]
                  (share! db item-id "items.resolve-access-request"
                          (cond-> {:request-id request-id :approve approve?} (and approve? role) (assoc :role role))
                          :on-success #(flow/dispatch ::load-access-requests item-id))))

;; ---------------------------------------------------------------------------
;; The workspace's public link access (Settings → General). Original: the
;; Security settings' "Public link access", [:public :workspace-external-links].

(flow/reg-sub ::link-access (fn [db] (get db ::link-access)))
(flow/reg-sub ::links-allowed? (fn [access] (not= "disabled" access)) [::link-access])

(defn load-link-access [db]
  (when-let [w (:active-workspace-id db)]
    (-> (api/service! "workspace.get-link-access" {:workspace-id w})
        (.then #(flow/dispatch ::link-access-loaded (:workspace-external-links %)))
        (.catch (fn [_] nil))))
  db)

(flow/reg-event ::load-link-access load-link-access)
(flow/reg-event ::link-access-loaded (fn [db access] (assoc db ::link-access access)))

(defn set-link-access
  "\"allowed\" or \"disabled\" (admins)."
  [db access]
  (-> (api/service! "workspace.set-link-access" {:workspace-id (:active-workspace-id db) :workspace-external-links access})
      (.then #(flow/dispatch ::link-access-loaded (:workspace-external-links %)))
      (.catch #(flow/dispatch ::failed (message-of %))))
  db)

(flow/reg-event ::set-link-access set-link-access)

;; ---------------------------------------------------------------------------
;; Who can open an item: the Share button's tooltip. Original: hgi.

(defn- section-id
  "The section `item-id` is in (its topmost folder), or nil."
  [db item-id]
  (loop [id item-id n 0]
    (let [item (items/get-item db id)]
      (cond
        (or (nil? item) (> n 64)) nil
        (= :section (:item-type item)) (:item-id item)
        :else (recur (:parent-id item) (inc n))))))

(flow/reg-sub ::section-id section-id)

(defn permission-summary
  "What the Share button says about who can open the item: a link's access
  first, else a team's members, else the workspace's. Original: hgi."
  [{:keys [shares links-allowed? team-name requests]}]
  (let [roles (if links-allowed? (set (keep #(when (= "link" (:kind %)) (:role %)) shares)) #{})
        can (cond (roles "editor") "edit" (roles "commenter") "comment" (seq roles) "view")
        n (count requests)]
    (cond-> (cond can (str "Current permissions: anyone with a link can " can)
                  team-name (str "Current permissions: shared with " team-name " team members")
                  :else "Current permissions: anyone in workspace can access")
      (pos? n) (str "\n" n " pending " (if (= 1 n) "request" "requests")))))

(flow/reg-sub ::permission-summary
              (fn [{:keys [shares links-allowed? team requests]} _]
                (permission-summary {:shares shares :links-allowed? links-allowed? :team-name (:name team) :requests requests}))
              (fn [item-id]
                {:shares [::shares item-id] :links-allowed? [::links-allowed?] :requests [::access-requests item-id]
                 :team [:team.state.workspace-teams/section-team [::section-id item-id]]}))
