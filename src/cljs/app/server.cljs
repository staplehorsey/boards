(ns app.server
  "Booting against the Boards server (server mode, see app.api): who is
  logged in, their workspaces, which one is active, and its items. The
  user's settings and preferences live on the server
  (account.update-user-data); the selected board is kept in this browser."
  (:require [clojure.string :as str]
            [app.api :as api]
            [app.transit :as transit]
            [board.comment.state :as comments]
            [board.state.geometry :as geometry]
            [board.input.state]
            [board.multiplayer.state]
            [items.model :as model]
            [items.realtime.state :as realtime]
            [board.multiplayer.smooth :as smooth]
            [items.state :as items]
            [items.state.select]
            [items.url]
            [local.browser-boards :as browser]
            [local.library :as library]
            [notifications.state]
            [uni.flow :as flow]))

(def ^:private workspace-key "boards.server.workspace")
(def ^:private guest-key "boards.server.guest-item")

(defn- storage-get [k] (try (js/localStorage.getItem k) (catch :default _ nil)))
(defn- forget-guest! [] (try (js/localStorage.removeItem guest-key) (catch :default _ nil)))
(defn- storage-set! [k v] (try (js/localStorage.setItem k v) (catch :default _ nil)))

(defn- selected-key [workspace-id] (str "boards.server.selected." workspace-id))

;; What a workspace's role lets the user do with its items: :readwrite, :comment
;; (a commenter: read, and comment) or :read.
(defn workspace-access [{:keys [editor commenter]}]
  (cond editor :readwrite commenter :comment :else :read))

(defn client-workspace
  "A server workspace ({workspace-id name plan plan-status role}) as the
  client keeps it under the user's :workspaces."
  [index {:keys [role] :as ws}]
  (assoc ws
         ;; A workspace whose trial ended or subscription lapsed is read-only until a plan is chosen.
         :editor (and (not (contains? #{"viewer" "commenter"} role)) (not (:read-only? ws)))
         :commenter (= "commenter" role)
         :admin (contains? #{"admin" "owner"} role)
         :guest false
         :added (js/Date. index)
         :plan-features (merge library/plan-features (:plan-features ws))
         ;; The workspace's policy switches (workspace.update's data).
         :data (or (:data ws) {})))

(defn- parse-settings
  "The user's settings, from the transit text the server keeps them as."
  [data]
  (let [settings (when (string? data) (try (transit/read data) (catch :default _ nil)))]
    (if (map? settings) settings {})))

(defn client-user
  "A server user ({:user-id :name :email :data :workspaces …}) as the client
  keeps it: its settings as a map, its workspaces as client-workspace makes them."
  [{:keys [workspaces data] :as user}]
  (assoc user
         :data (parse-settings data)
         :workspaces (vec (map-indexed client-workspace workspaces))))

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
        asked (url-workspace-id)
        ;; ?workspace= is an id, or the workspace's URL key (/w/{key}).
        by-key (some #(when (and asked (= (str/lower-case (str asked)) (:workspace-key %))) (:workspace-id %)) workspaces)
        candidates [(or by-key asked)
                    (:workspace-id @api/server-config)
                    (some-> (storage-get workspace-key) uuid)]]
    (or (some #(when (contains? ids %) %) candidates)
        (:workspace-id (first workspaces)))))

(defn switch-workspace!
  "Opens workspace `workspace-id` (reloading the app on it)."
  [workspace-id]
  (storage-set! workspace-key (str workspace-id))
  (forget-guest!)
  (js/location.assign (str "/?workspace=" workspace-id)))

(defn- ensure-workspace
  "The user, with a workspace created for them if they have none. An
  anonymous visitor of a share link (:visitor?) has none and gets none."
  [user]
  (if (or (seq (:workspaces user)) (:visitor? user))
    (js/Promise.resolve user)
    (-> (api/call! "workspace.create" {:name (str (or (not-empty (:name user)) "My") "'s workspace")})
        (.then #(api/call! "account.get-user" {})))))

(defn- url-item-id
  "?item=<id> opens a board or folder shared with the user (a share link or an
  invitation lead there); it is taken off the URL."
  []
  (let [params (js/URLSearchParams. js/location.search)
        id (.get params "item")]
    (when id
      (.delete params "item")
      (let [q (str params)]
        (js/history.replaceState nil "" (str js/location.pathname (when (seq q) (str "?" q)) js/location.hash))))
    (some-> id uuid)))

(defn guest-workspace
  "The workspace of a shared item, as a guest has it: no My boards, no
  Trash, and the right to edit only if the share gives it. Original: a
  workspace with :guest true."
  [workspace-id role shared-item-id]
  {:workspace-id workspace-id :name "Shared with you" :guest true :editor (= "member" role) :commenter (= "commenter" role) :admin false
   :shared-item-id shared-item-id
   :added (js/Date. 0) :plan-features library/plan-features :data {} :role role})

(defn- load-workspace
  "The boot data for member workspace `workspace-id` of `user`."
  [user workspace-id selected-id]
  (let [workspace (some #(when (= workspace-id (:workspace-id %)) %) (:workspaces user))
        access (workspace-access workspace)]
    (storage-set! workspace-key (str workspace-id))
    (-> (realtime/load-items workspace-id access)
        (.then (fn [items]
                 (let [;; The member's private section and the workspace's shared one come with the
                       ;; account (account.get-user); a server from before them: the workspace's own
                       ;; section (not a team's, those carry their :team-id).
                       section-id (or (:private-section-id workspace)
                                      (:item-id (some #(when (and (= :section (:item-type %)) (not (get-in % [:data :team-id]))) %) items)))
                       trash (some #(when (= :trash (:item-type %)) %) items)
                       user (update user :workspaces
                                    (fn [wss] (mapv #(cond-> %
                                                       (= workspace-id (:workspace-id %))
                                                       (assoc :private-section-id section-id
                                                              :trash-id (:item-id trash)))
                                                    wss)))]
                   {:user user
                    :workspace-id workspace-id
                    :items items
                    :preferences (not-empty (:data user))
                    :selected-id (or selected-id (some-> (storage-get (selected-key workspace-id)) uuid))}))))))

(defn- load-guest
  "The boot data for a shared item the user is a guest of (not a member of its
  workspace): the shared item and what is in it, in a guest workspace."
  [user {:keys [role workspace-id items]} item-id]
  (let [workspace (guest-workspace workspace-id role item-id)
        user (update user :workspaces conj workspace)]
    {:user user :workspace-id workspace-id :items items :guest? true
     :preferences (not-empty (:data user)) :selected-id item-id}))

(defn- url-path-item-id
  "The item the page's address names by its short id (a board's own URL,
  /<title-words>-<short id>), if it looks like one."
  []
  (let [short (items.url/short-id-from-slug (last (str/split js/location.pathname #"/")))]
    (when (>= (count short) 20) (model/short-id->uuid short))))

(defn- url-item-param
  "?item=<id>, left on the URL."
  []
  (some-> (.get (js/URLSearchParams. js/location.search) "item") uuid))

(defn- get-user
  "The account (account.get-user). Someone not signed in who opens an item
  anyone may open (its public access) gets a visitor session for it first
  (account.get-visitor-token, as the original), and then has it in ?item=;
  anyone else goes to the login."
  []
  (let [never (js/Promise. (fn [_ _] nil))
        login! (fn [] (api/go-to-login!) never)]
    (-> (api/fetch-action "account.get-user" {} {:no-login? true})
        (.then #(:body %))
        (.catch (fn [e]
                  (if (= 401 (:status e))
                    (if-let [candidate (or (url-item-param) (url-path-item-id))]
                      (-> (api/fetch-action "account.get-visitor-token" {:item-id (str candidate)} {:no-login? true})
                          (.then (fn [{:keys [body]}]
                                   (let [params (js/URLSearchParams. js/location.search)]
                                     (.set params "item" (str (:item-id body)))
                                     (js/history.replaceState nil "" (str js/location.pathname "?" params js/location.hash)))
                                   (api/call! "account.get-user" {})))
                          (.catch (fn [_] (login!))))
                      ;; Someone who made boards in this browser without an account has them back.
                      (if (or (browser/requested?) (browser/chosen?)) ::browser (login!)))
                    (throw e)))))))

(defn load!
  "Resolves with what app.boot/boot-server needs, or rejects (a 401 has
  already gone to the login page). With ?item= (or a board's own URL that
  isn't in the user's workspaces) the item opens: in its workspace for a
  member, else as a guest of it (items.sync-shared), by a share or its
  public access. An item the user can't open (no access, or a password to
  enter) opens the user's own workspace with that item's pane showing why
  (:item-error)."
  []
  (-> (get-user)
      (.then (fn [user] (if (= ::browser user) user (ensure-workspace user))))
      (.then (fn [user]
               (if (= ::browser user)
                 user
               (let [user (client-user user)
                     asked (url-item-id)
                     path-item (when-not asked (url-path-item-id))
                     ;; A reload while a guest: the URL no longer has ?item=.
                     remembered (when (and (nil? asked) (nil? path-item)) (some-> (storage-get guest-key) uuid))
                     item-id (or asked remembered)
                     open-own (fn [selected error]
                                (forget-guest!)
                                (cond
                                  (not (:visitor? user))
                                  (-> (load-workspace user (pick-workspace (:workspaces user)) selected)
                                      (.then #(cond-> % error (assoc :item-error error))))

                                  ;; A visitor (no workspace of their own) sees why the link
                                  ;; doesn't open (its password page), in an empty guest workspace.
                                  error
                                  (js/Promise.resolve
                                   (assoc (load-guest user {:role "viewer" :workspace-id (random-uuid) :items []} nil)
                                          :item-error error))

                                  ;; Past the link, a visitor signs in.
                                  :else (do (api/go-to-login!) (js/Promise. (fn [_ _] nil)))))
                     open-shared (fn [item-id]
                                   (-> (realtime/load-shared-items item-id)
                                       (.then (fn [{:keys [workspace-id] :as shared}]
                                                (cond
                                                  (some #(= workspace-id (:workspace-id %)) (:workspaces user))
                                                  (if remembered (open-own nil nil) (do (forget-guest!) (load-workspace user workspace-id item-id)))

                                                  :else
                                                  (do (storage-set! guest-key (str item-id))
                                                      (load-guest user shared item-id)))))
                                       (.catch (fn [e]
                                                 (js/console.warn "Opening the shared item failed" e)
                                                 (case (or (:status e) (.-status e))
                                                   ;; Its public access has a password.
                                                   423 (open-own nil {:item-id item-id :error :password-required
                                                                      :details {:item-id item-id}})
                                                   403 (open-own nil {:item-id item-id :error :forbidden})
                                                   404 (open-own nil {:item-id item-id :error :not-found})
                                                   (open-own asked nil))))))]
                 (cond
                   ;; A visitor asks for the boards they keep in this browser (local.browser-boards),
                   ;; or has them and opens the app's own address.
                   (and (:visitor? user) (or (browser/requested?) (and (browser/chosen?) (nil? asked) (nil? path-item))))
                   ::browser

                   item-id (open-shared item-id)
                   ;; A board's own URL: of the user's workspace, or one anyone may open
                   ;; (its public access, once its password if it has one is known).
                   path-item
                   (.then (api/call! "items.open-public" {:item-id path-item})
                          (fn [{:keys [member?]}] (if member? (open-own nil nil) (open-shared path-item)))
                          (fn [e]
                            (if (= 423 (:status e))
                              (open-own nil {:item-id path-item :error :password-required :details {:item-id path-item}})
                              (open-own nil nil))))
                   :else (open-own asked nil))))))))

(defn browser-library?
  "Whether `loaded` (what load! resolved with) says to open the boards kept in this browser."
  [loaded]
  (= ::browser loaded))

(defn watch-client-state!
  "Keeps the selected board in this browser."
  []
  (add-watch flow/app-db ::client-state
             (fn [_ _ old new]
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
             ;; Changes waiting to be written or acknowledged.
             :saving (fn [] (realtime/saving?))
             :syncState (fn [id] (clj->js (realtime/sync-state (uuid id))))
             ;; The object whose text is being edited here, if any.
             :editing (fn [] (some-> (flow/sub @flow/app-db :board.input.state/input-object-id) str))
             :openRooms (fn [] (clj->js (vec (realtime/open-rooms))))
             ;; How others' motion is played back here (board.multiplayer.smooth).
             :smoothing (fn [] (clj->js (smooth/clocks-now)))
             :dropConnection realtime/drop-connection!
             :workspaceId (fn [] (str (:active-workspace-id @flow/app-db)))
             :selectedId (fn [] (str (:items.state.select/selected-item-id @flow/app-db)))
             ;; Where another browser opens the selected item.
             :selectedUrl (fn [] (let [db @flow/app-db]
                                   (some->> (items/get-item db (:items.state.select/selected-item-id db))
                                            (flow/sub db :items.url/labeled-url))))
             :objects (fn []
                        (let [db @flow/app-db
                              board-id (:items.state.select/selected-item-id db)]
                          (clj->js (for [o (vals (get-in db [:items board-id :woc :items]))
                                         :when (= :object (:item-type o))]
                                     {:id (str (:item-id o))
                                      :type (some-> (get-in o [:data :object-type]) name)
                                      :text (apply str (texts (get-in o [:data :content])))
                                      :deleted (boolean (:deleted o))
                                      :rendered (some? (or (get-in o [:data :gfx]) (get-in o [:data :rgfx])))
                                      :link (when (= :link (get-in o [:data :object-type]))
                                              #js {:title (get-in o [:data :enrich-title]) :icon (get-in o [:data :icon-url])
                                                   :url (get-in o [:data :url])})
                                      :attachment (some-> (get-in o [:data :attachment]) (update :state name) (update :attachment-id str) clj->js)
                                      :crop (some-> (get-in o [:data :crop]) clj->js)
                                      :rect (clj->js (get-in o [:data :rect]))}))))
             ;; What the client computed for each object of the open board (rects, text
             ;; rects, connector paths and labels), and the objects a touch would change.
             :geometry (fn [] (let [db @flow/app-db]
                                (clj->js (geometry/geometry db (:items.state.select/selected-item-id db)))))
             :unsettled (fn [] (let [db @flow/app-db]
                                 (clj->js (geometry/unsettled db (:items.state.select/selected-item-id db)))))
             :comments (fn []
                         (let [db @flow/app-db
                               board-id (:items.state.select/selected-item-id db)]
                           (clj->js (for [c (vals (get-in db [:items board-id :woc :items]))
                                          :when (= :comment (:item-type c))]
                                      {:id (str (:item-id c))
                                       :text (comments/content->text (get-in c [:data :content]))
                                       :userId (some-> (get-in c [:data :user-id]) str)
                                       :attachedTo (some-> (get-in c [:data :attached-to-id]) str)
                                       :resolved (some? (get-in c [:data :resolved]))
                                       :deleted (boolean (:deleted c))
                                       :pos (clj->js (get-in c [:data :pos]))}))))
             :openComment (fn [] (some-> (::comments/open @flow/app-db) :thread-id str))
             :notifications (fn []
                              (let [root (:notifications.state/root @flow/app-db)]
                                (clj->js {:unread (:unread-count root) :total (:total-count root)
                                          :items (for [n (:notifications root)]
                                                   {:id (str (:notification-id n)) :reason (:notification-reason n) :read (boolean (:read n))
                                                    :text (:excerpt n)})})))
             :settings (fn [] (clj->js (get-in @flow/app-db [:user :data :settings])))
             :account (fn []
                        (let [db @flow/app-db
                              ws (some #(when (= (:active-workspace-id db) (:workspace-id %)) %)
                                       (get-in db [:user :workspaces]))]
                          (clj->js {:editor (boolean (:editor ws)) :guest (boolean (:guest ws)) :role (:role ws) :name (:name ws)
                                    :workspaces (count (get-in db [:user :workspaces]))
                                    :members (count (get-in db [:members (:active-workspace-id db) :members]))
                                    :access (some-> (items/get-item db (:private-section-id ws)) :access name)})))
             :tree (fn []
                     (clj->js (for [item (items/all-items @flow/app-db)
                                    :when (#{:folder :file :section :multipage} (:item-type item))]
                                {:id (str (:item-id item)) :type (name (:item-type item))
                                 :parent (str (:parent-id item))
                                 :access (some-> (:access item) name)
                                 :title (or (get-in item [:data :title]) (get-in item [:data :name]))
                                 :removed (some? (get-in item [:data :removed]))})))
             :presence (fn []
                         (let [db @flow/app-db]
                           (clj->js (for [[board users] (:board.multiplayer.state/mp db)
                                          [connection {:keys [name pos selection]}] users]
                                      {:board (str board) :connection connection :name name :pos pos
                                       :selection (map str selection)}))))}))
