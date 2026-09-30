(ns app.api
  "Account session state and the service boundary. The local library is always
  logged in, and service calls are answered locally, as the reference's host
  adapter answers them (src/bridge.js, over the original $W.Lv)."
  (:require [uni.flow :as flow]))

(defn logged-in? [db] (:logged-in? db))
(flow/reg-sub ::logged-in? logged-in?)
(flow/reg-sub ::shift-token :shift-token)

;; The original reads the session cookie (zfb); the local app has one user.
(flow/reg-event ::init (fn [db] (assoc db :logged-in? true)))

(def unavailable-message "This feature still depends on an unavailable online service.")

(defn- local-response
  "The body the local host returns for `action`, or ::unsupported."
  [db action _params]
  (case action
    "account.get-user" (:user db)
    "account.get-avatar" {:name "Local user" :first-name "Local user" :initials "L"}
    "workspace.list-members" [(:user db)]
    "workspace.get-member-stats" {:editors 1 :members 1}
    ("team.get-workspace-teams" "integrations.get-all" "items.list-recents") []
    ("items.remove-recent" "items.update-recent" "account.accept-terms" "account.update-user-data") {}
    ::unsupported))

(defn request
  "Performs service call {:action :params}: calls (on-success {:status :body})
  or (on-failure {:status :body}) on a later tick, like the host's replies.
  Returns db unchanged."
  [db {:keys [action params]} on-success on-failure]
  (let [body (local-response db action params)]
    (if (= ::unsupported body)
      (do (js/console.warn unavailable-message action)
          (when on-failure (js/setTimeout #(on-failure {:status 501 :body {:message unavailable-message}}))))
      (when on-success (js/setTimeout #(on-success {:status 200 :body body}))))
    db))
