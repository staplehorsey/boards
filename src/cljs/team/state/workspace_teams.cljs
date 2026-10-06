(ns team.state.workspace-teams
  "Teams of a workspace. Original: AG/Sgc (main.js:207939-207990, 440208-440230)."
  (:require [app.api :as api]
            [clojure.string :as str]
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

;; ---------------------------------------------------------------------------
;; Team sections

(flow/reg-sub ::section-team
              ;; The team whose section is `section-id` (nil for My boards and any other item).
              ;; Original: BG, asked with a section's id.
              (fn [{:keys [teams]} section-id]
                (some #(when (= section-id (:section-id %)) %) (vals teams)))
              (fn [_section-id] {:teams [::active-workspace-teams]}))

(flow/reg-sub ::tree-teams
              ;; The teams the navbar shows a section for: those the user can open (members of private
              ;; ones; an admin who is not in one sees it in the settings only), by name.
              (fn [teams]
                (->> (vals teams)
                     (filter #(and (:section-id %) (or (not (:private? %)) (:member? %))))
                     (sort-by #(str/lower-case (or (:name %) "")))))
              [::active-workspace-teams])

(defn update-team
  "Changes team `team-id` (any of :name, :icon, :color and :private?): shown at
  once, and kept by the server. Original: mnc (team.update)."
  [db team-id changes]
  (let [w (flow/sub db :workspace.state.get/active-workspace-id)
        db (update-teams db w update-in [:teams team-id] merge changes)]
    (api/request db {:action "team.update" :params (assoc changes :team-id team-id)}
                 (fn [_] nil)
                 (fn [_] (flow/dispatch ::reload)))))

(flow/reg-event ::update-team update-team)

(defn reload
  "Reads the teams again (after another browser or a member changed them)."
  [db]
  (let [w (flow/sub db :workspace.state.get/active-workspace-id)]
    (load-all-teams (update-teams db w dissoc :state) w)))

(flow/reg-event ::reload reload)

(defn join-team
  "Makes the user a member of open team `team-id`. Original: JEe."
  [db team-id]
  (api/request db {:action "team.join" :params {:team-id team-id}}
               (fn [_] (flow/dispatch ::reload))
               (fn [_] (flow/dispatch ::reload))))

(flow/reg-event ::join-team join-team)
