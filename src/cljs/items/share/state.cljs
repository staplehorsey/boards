(ns items.share.state
  "Sharing a board or folder with a person (by email), a team of the
  workspace, or anyone with a link, as an editor or a viewer; and the items
  shared with the user. Original: items.share.state (show-share-menu, the
  share service) over the server's items.share, items.list-shares,
  items.unshare and items.list-shared-with-me (docs/SERVER.md).
  The local app shares nothing: there is nobody to share with."
  (:require [app.api :as api]
            [app.root.state :as root]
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

(defn show-share-menu
  "Opens the Share dialog of item `item-id`, on `:initial-tab` (:share, or
  :embed for a board). Original: show-share-menu."
  [db item-id & [{:keys [initial-tab]}]]
  (-> (dissoc db ::error ::new-link)
      (root/set-modal-view modal-id {:item-id item-id :initial-tab initial-tab})
      (load-shares item-id)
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
