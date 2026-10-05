(ns team.state.workspace-teams
  "Teams of a workspace. Original: AG/Sgc (main.js:207939-207990, 440208-440230)."
  (:require [app.api :as api]
            [uni.flow :as flow]
            [workspace.state.get]))

(defn- update-teams [db workspace-id f & args]
  (apply update-in db [::teams workspace-id] f args))

(flow/reg-sub ::teams (fn [db workspace-id] (get-in db [::teams workspace-id :teams])))

(defn load-teams-success [db workspace-id {:keys [body]}]
  (update-teams db workspace-id assoc :teams (into {} (map (juxt :team-id identity)) body)
                :state :complete :last-update-at (js/Date.)))

(defn load-all-teams
  ([db] (load-all-teams db (flow/sub db :workspace.state.get/active-workspace-id)))
  ([db workspace-id]
   ;; Only for workspaces with teams enabled (Ugc): not a guest's, and not
   ;; while loading.
   (if (or (nil? workspace-id)
           (= :loading (get-in db [::teams workspace-id :state]))
           (:guest (flow/sub db :workspace.state.get/workspace workspace-id)))
     db
     (-> (api/request db {:action "team.get-workspace-teams" :params {:workspace-id workspace-id}}
                      #(flow/dispatch ::load-teams-success workspace-id %)
                      #(flow/dispatch ::load-teams-fail workspace-id %))
         (update-teams workspace-id assoc :state :loading)))))

(flow/reg-event ::load-all-teams load-all-teams)
(flow/reg-event ::load-teams-success load-teams-success)
(flow/reg-event ::load-teams-fail (fn [db workspace-id _] (update-teams db workspace-id assoc :state :error)))

;; Reading the active workspace's teams loads them the first time. Original: Xgc.
(flow/reg-sub ::active-workspace-teams
              (fn [db]
                (let [workspace-id (flow/sub db :workspace.state.get/active-workspace-id)
                      {:keys [state teams]} (get-in db [::teams workspace-id])]
                  (when (and workspace-id (nil? state)) (flow/dispatch ::load-all-teams))
                  teams)))

(flow/reg-sub ::ready?
              ;; Original: Qgc over last-update-at (Ngc).
              (fn [db]
                (some? (get-in db [::teams (flow/sub db :workspace.state.get/active-workspace-id) :last-update-at]))))

(flow/reg-sub ::team
              ;; Original: BG. Asking for a team that isn't among the loaded
              ;; ones reloads the teams (it may be new).
              (fn [{:keys [teams ready?]} team-id]
                (let [team (get teams team-id)]
                  (when (and ready? (nil? team)) (flow/dispatch ::load-all-teams))
                  team))
              (fn [_team-id] {:teams [::active-workspace-teams] :ready? [::ready?]}))
