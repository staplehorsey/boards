(ns account.avatar.state
  "User avatars: a member of the open workspace is drawn from the member
  (their name, initials and a color of their id), anyone else from
  account.get-avatar. Original: kic/iic/jic/mic and B1 (main.js:206955-206980,
  439443)."
  (:require [app.api :as api]
            [board.multiplayer.state :as mp]
            [clojure.string :as str]
            [uni.flow :as flow]
            [workspace.state.members]))

(defn- avatar-key [{:keys [user-id workspace-id token-id]}] [user-id workspace-id token-id])

(flow/reg-sub ::avatar (fn [db opts] (get-in db [::avatars (avatar-key opts)])))

(defn load-avatar-success [db path {:keys [body]} {:keys [dispatch-on-success]}]
  (if (map? body)
    (cond-> (assoc-in db path body)
      dispatch-on-success (flow/dispatch-next (first dispatch-on-success) (concat (rest dispatch-on-success) [body])))
    (do (js/console.warn "load-avatar-success failed because body is a string:" body)
        db)))

(defn load-avatar [db {:keys [user-id workspace-id token-id] :as opts}]
  (let [path [::avatars (avatar-key opts)]]
    (if (get-in db path)
      db
      (-> (api/request db {:action "account.get-avatar"
                           :params (cond-> {} user-id (assoc :user-id user-id) workspace-id (assoc :workspace-id workspace-id)
                                           token-id (assoc :token-id token-id))}
                       #(flow/dispatch ::load-avatar-success path % opts)
                       #(flow/dispatch ::load-avatar-fail path % opts))
          (assoc-in path {:loading? true})))))

(flow/reg-event ::load-avatar load-avatar)
(flow/reg-event ::load-avatar-success load-avatar-success)
(flow/reg-event ::load-avatar-fail (fn [db path _ _] (assoc-in db path {:error? true})))

(defn- avatar-or-load
  "The loaded avatar for `opts`, starting its load when unknown. Original: mic."
  [db opts]
  (let [a (get-in db [::avatars (avatar-key opts)])]
    (when-not a (flow/dispatch ::load-avatar opts))
    (when (and a (not (:loading? a)) (not (:error? a))) a)))

(defn- member-name
  "The first and last name, joined. Original: Tv."
  [{:keys [first-name last-name]}]
  (str/join " " (remove str/blank? [first-name last-name])))

(defn- initials
  "The first letters of the first and last name; else two letters of the
  first name, the last name or the email. Original: Zqb."
  [{:keys [first-name last-name email]}]
  (let [first-name (not-empty first-name) last-name (not-empty last-name)
        letters (fn [s n] (subs s 0 (min n (count s))))]
    (str/upper-case
     (cond (and first-name last-name) (str (letters first-name 1) (letters last-name 1))
           first-name (letters first-name 2)
           last-name (letters last-name 2)
           (not-empty email) (letters email 2)
           :else ""))))

(defn member-avatar
  "A workspace member as an avatar: the member with a color picked by their
  id, their name as first and last name, and initials. Original: aic / $hc."
  [{:keys [user-id] :as member}]
  (merge member {:color (mp/user-color user-id)
                 :name (member-name member)
                 :initials (initials member)}))

(defn- workspace-member
  "The member `user-id` of the active workspace, once its members are loaded."
  [db user-id]
  (let [workspace-id (:active-workspace-id db)]
    (get-in db [:members workspace-id :members user-id])))

;; Original: B1 (user-avatar). The member of the workspace comes first (its
;; members are loaded for the workspace), else the avatar the service knows.
(flow/reg-sub ::user-avatar
              (fn [db user-id]
                (when user-id
                  ;; A member without a first or last name (the local user has only a
                  ;; name and an email) is named by the avatar service, as in the original.
                  (if-let [member (some-> (workspace-member db user-id)
                                          (as-> m (when (or (not-empty (:first-name m)) (not-empty (:last-name m))) m)))]
                    (member-avatar member)
                    (avatar-or-load db {:user-id user-id})))))

;; The avatar the service knows, ignoring the workspace's members. The
;; thumbnails render outside the workspace (the host adapter), so their author
;; names come from here: the service names the local user "Local user".
(flow/reg-sub ::service-avatar
              (fn [db user-id] (when user-id (avatar-or-load db {:user-id user-id}))))

(flow/reg-sub ::loaded-avatars (fn [db] (::avatars db)))
