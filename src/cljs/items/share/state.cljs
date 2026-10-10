(ns items.share.state
  "Sharing a board or folder with a person (by email) or a team of the
  workspace, as an editor, commenter or viewer; its public access (anyone
  with its link: the item's own address, `:public {:access :password
  :allow-visitor-updates}`); and the items shared with the user. Original:
  items.share.state (show-share-menu, the share service) over the server's
  items.share, items.list-shares, items.unshare, items.get-public-access,
  items.set-public-access and items.list-shared-with-me (docs/SERVER.md).
  The local app shares nothing: there is nobody to share with."
  (:require [app.api :as api]
            [app.root.state :as root]
            [items.state :as items]
            [team.state.workspace-teams]
            [uni.flow :as flow]
            [workspace.state.get]
            [workspace.state.members :as members]))

(def modal-id ::share-dialog)

(declare load-access-requests)

;; ---------------------------------------------------------------------------
;; The shares of an item

(flow/reg-sub ::shares (fn [db item-id] (get-in db [::shares item-id])))
(flow/reg-sub ::error (fn [db] (::error db)))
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

(declare load-link-access load-public load-member-access load-inherited-shares)

(defn show-share-menu
  "Opens the Share dialog of item `item-id`, on `:initial-tab` (:share, or
  :embed for a board). It reads the item's shares, public access and
  requests, and the workspace's members (whom Invite suggests, and how many
  the permissions count). Original: show-share-menu."
  [db item-id & [{:keys [initial-tab]}]]
  (let [w (:active-workspace-id db)]
    (cond-> (-> (dissoc db ::error)
                (root/set-modal-view modal-id {:item-id item-id :initial-tab initial-tab})
                (load-shares item-id)
                (load-public item-id)
                (load-link-access)
                (load-access-requests item-id)
                (load-member-access item-id)
                (load-inherited-shares item-id))
      w (-> (members/load-members w) (members/load-stats w)))))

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
                (fn [db item-id email role & [message]]
                  (share! db item-id "items.share" (cond-> {:item-id item-id :email email :role role}
                                                     (seq message) (assoc :message message)))))

(flow/reg-event ::share-with-team
                (fn [db item-id team-id role & [message]]
                  (share! db item-id "items.share" (cond-> {:item-id item-id :team-id team-id :role role}
                                                     (seq message) (assoc :message message)))))

;; ---------------------------------------------------------------------------
;; The shares of the folders an item is in (they apply to it too). Original:
;; the share menu's "Inherited from" list (pTf).

(flow/reg-sub ::inherited-shares (fn [db item-id] (get-in db [::inherited-shares item-id])))

(defn load-inherited-shares [db item-id]
  (-> (api/service! "items.list-inherited-shares" {:item-id item-id})
      (.then #(flow/dispatch ::inherited-shares-loaded item-id %))
      (.catch (fn [_] nil)))
  db)

(flow/reg-event ::inherited-shares-loaded (fn [db item-id shares] (assoc-in db [::inherited-shares item-id] (vec shares))))

;; ---------------------------------------------------------------------------
;; What the workspace's members may do with an item (server member_access.rs):
;; {:kind "private"|"workspace" :editors :viewers :own? :inherited-from
;; :can-change? :owner-id}. Original: the item policy's workspace access (UQa).

(flow/reg-sub ::member-access (fn [db item-id] (get-in db [::member-access item-id])))

(defn load-member-access [db item-id]
  (-> (api/service! "items.get-member-access" {:item-id item-id})
      (.then #(flow/dispatch ::member-access-loaded item-id %))
      (.catch (fn [_] nil)))
  db)

(flow/reg-event ::load-member-access load-member-access)
(flow/reg-event ::member-access-loaded (fn [db item-id m] (assoc-in db [::member-access item-id] m)))

(flow/reg-event ::set-member-access
                ;; `changes`: :editors and/or :viewers, or {:reset true}.
                (fn [db item-id changes]
                  (-> (api/service! "items.set-member-access" (assoc changes :item-id item-id))
                      (.then (fn [_] (flow/dispatch ::done) (flow/dispatch ::load-member-access item-id)))
                      (.catch #(flow/dispatch ::failed (message-of %))))
                  (-> db (dissoc ::error) (assoc ::busy? true)
                      (update-in [::member-access item-id] merge (dissoc changes :reset)))))

;; ---------------------------------------------------------------------------
;; Public access: anyone who opens the item's own address. Original: the share
;; menu's "Anyone with a link" (PTf), its password (ATf) and "Allow anonymous
;; comments" (DTf), over [:policy :public].

(flow/reg-sub ::public (fn [db item-id] (get-in db [::public item-id])))

(defn load-public [db item-id]
  (-> (api/service! "items.get-public-access" {:item-id item-id})
      (.then #(flow/dispatch ::public-loaded item-id %))
      (.catch (fn [_] nil)))
  db)

(flow/reg-event ::load-public load-public)
(flow/reg-event ::public-loaded (fn [db item-id public] (assoc-in db [::public item-id] public)))

(flow/reg-event ::set-public-access
                ;; `changes`: any of :access ("disabled" "view" "comment" "readwrite"),
                ;; :password (nil takes it off), :allow-visitor-updates.
                (fn [db item-id changes]
                  (-> (api/service! "items.set-public-access" (assoc changes :item-id item-id))
                      (.then (fn [_] (flow/dispatch ::done) (flow/dispatch ::load-public item-id)))
                      (.catch #(flow/dispatch ::failed (message-of %))))
                  (-> db (dissoc ::error) (assoc ::busy? true))))

(flow/reg-event ::reset-public
                ;; The item's own settings go (its public access, its members' access): the
                ;; folder it is in decides again. Original: the share menu's Reset (QTf).
                (fn [db item-id]
                  (-> (js/Promise.all #js [(api/service! "items.set-public-access" {:item-id item-id :reset true})
                                           (api/service! "items.set-member-access" {:item-id item-id :reset true})])
                      (.then (fn [_] (flow/dispatch ::done) (flow/dispatch ::load-public item-id)
                               (flow/dispatch ::load-member-access item-id)))
                      (.catch #(flow/dispatch ::failed (message-of %))))
                  (-> db (dissoc ::error) (assoc ::busy? true))))

(flow/reg-event ::change-share
                ;; Another role for a share: the same person or team, shared with again.
                (fn [db item-id {:keys [kind email grantee-id]} role]
                  (share! db item-id "items.share" (cond-> {:item-id item-id :role role}
                                                     (= "team" kind) (assoc :team-id grantee-id)
                                                     (not= "team" kind) (assoc :email email)))))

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

(defn- permission-case
  "Who can open the item, as the Share button tells it: anyone with its link,
  a team's members, the people it is shared with beyond its owner, only its
  owner (in their Private), or the workspace. Original: hgi."
  [{:keys [public links-allowed? team-name private? shares]}]
  (let [can (when links-allowed? ({"view" "view" "comment" "comment" "readwrite" "edit"} (:access public)))]
    (cond can [:public can]
          team-name [:team team-name]
          (and private? (seq shares)) [:shared (count shares)]
          private? [:private]
          :else [:workspace])))

(defn permission-summary
  "What the Share button's tooltip says about who can open the item, and the
  requests for access waiting. Original: hgi."
  [{:keys [requests thing] :or {thing "this board"} :as m}]
  (let [[k x] (permission-case m)
        n (count requests)]
    (cond-> (case k
              :public (str "Current permissions: anyone with a link can " x)
              :team (str "Current permissions: shared with " x " team members")
              :shared (str "Currently shared with " x " more")
              :private (str "Current permissions: only you can access " thing)
              "Current permissions: anyone in workspace can access")
      (pos? n) (str "\n" n " pending " (if (= 1 n) "request" "requests")))))

(defn permission-icon
  "The Share button's icon: a globe when anyone with the link can open the
  item, a lock when only its owner can, else people. Original: hgi."
  [m]
  (case (first (permission-case m))
    :public :globe-abstract-16
    :private :lock-outline-16
    :people-outlined-16))

(flow/reg-sub ::permission-inputs
              (fn [{:keys [public links-allowed? team requests section workspace shares item members]} _]
                {:public public :links-allowed? links-allowed? :team-name (:name team) :requests requests :shares shares
                 ;; Private, unless a members' setting opened it to the workspace.
                 :private? (and section (= section (:private-section-id workspace))
                                (contains? #{nil "none"} (:editors members)))
                 :thing (str "this " (if (= :folder (:item-type item)) "folder" "board"))})
              (fn [item-id]
                {:public [::public item-id] :links-allowed? [::links-allowed?] :requests [::access-requests item-id]
                 :team [:team.state.workspace-teams/section-team [::section-id item-id]]
                 :section [::section-id item-id] :workspace [:workspace.state.get/active-workspace]
                 :shares [::shares item-id] :item [:items.state/item item-id] :members [::member-access item-id]}))

(flow/reg-sub ::permission-summary (fn [m _] (permission-summary m)) (fn [item-id] [::permission-inputs item-id]))
(flow/reg-sub ::permission-icon (fn [m _] (permission-icon m)) (fn [item-id] [::permission-inputs item-id]))
