(ns account.avatar.state
  "User avatars (the local user's initials and name). Original: kic/iic/jic
  (main.js:206955-206980)."
  (:require [app.api :as api]
            [uni.flow :as flow]))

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

;; TODO(port): the workspace member fallback (:workspace-member) of B1.
(flow/reg-sub ::user-avatar (fn [db user-id] (when user-id (avatar-or-load db {:user-id user-id}))))
