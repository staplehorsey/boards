(ns workspace.state.role-request
  "A viewer's request for editor access. Original: cse (calls
  workspace.request-role-change with the role :editor and the workspace id) and
  ase (the \"Editor access request sent!\" snackbar, main.js:244073-244083).
  The server tells the workspace's admins, who approve or deny it in the
  workspace settings' Members tab (docs/SERVER.md, `workspace.*-role-request*`)."
  (:require [app.api :as api]
            [app.snackbar.state]
            [uni.flow :as flow]
            [workspace.state.get]))

(defn- active-workspace-id [db] (flow/sub db :workspace.state.get/active-workspace-id))

;; Whether the user has asked and is waiting, in the open workspace.
(flow/reg-sub ::requested?
              (fn [db] (boolean (get-in db [::requested (active-workspace-id db)]))))

(defn- snackbar! [m] (flow/dispatch :app.snackbar.state/show-snackbar m))

(defn request-editor-access
  "Asks the workspace's admins to make the user an editor. Original: cse."
  [db]
  (let [w (active-workspace-id db)]
    (when (and w (api/server-mode?))
      (-> (api/call! "workspace.request-role-change" {:workspace-id w :role :editor})
          (.then (fn [_]
                   (flow/dispatch ::set-requested w true)
                   (snackbar! {:icon :check-square-outline-20 :icon-color "oklch(73% 0.108778 184)" :duration 4000
                               :title "Editor access request sent!"})))
          (.catch (fn [e]
                    (snackbar! {:icon :alert-triangle-20 :icon-color "oklch(70% 0.1776 16)"
                                :title (or (get-in e [:body :message]) "Couldn't send the request, please try again")})))))
    db))

(flow/reg-event ::request-editor-access request-editor-access)

(defn set-requested [db workspace-id requested?]
  (assoc-in db [::requested workspace-id] requested?))

(flow/reg-event ::set-requested set-requested)

(defn load-request
  "Reads whether the user's request is still waiting (a viewer opening the workspace)."
  [db]
  (let [w (active-workspace-id db)]
    (when (and w (api/server-mode?) (flow/sub db :workspace.state.get/viewer?))
      (-> (api/call! "workspace.get-role-request" {:workspace-id w})
          (.then #(flow/dispatch ::set-requested w (boolean (:requested %))))
          (.catch (fn [_] nil))))
    db))

(flow/reg-event ::load-request load-request)
