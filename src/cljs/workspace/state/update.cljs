(ns workspace.state.update
  "Changing the active workspace: its name and its policy switches (the
  workspace's data: who may invite, file uploads, sharing outside the
  workspace), shown at once and kept by the server (workspace.update).
  Original: workspace.state.update (oG, pG, bgc, dgc; main.js:207829-207893)."
  (:require [app.api :as api]
            [uni.flow :as flow]
            [workspace.state.get]))

(defn- deep-merge [a b]
  (if (and (map? a) (map? b)) (merge-with deep-merge a b) b))

(defn update-local-workspace
  "Merges `changes` ({:workspace-id :name :data}) into the user's copy of the
  workspace. Original: oG."
  [db {:keys [workspace-id name data]}]
  (update-in db [:user :workspaces]
             (fn [workspaces]
               (mapv #(cond-> %
                        (= workspace-id (:workspace-id %))
                        (-> (cond-> name (assoc :name name))
                            (update :data deep-merge data)))
                     workspaces))))

(flow/reg-event ::update-local-workspace update-local-workspace)

(flow/reg-event ::update-failed
                (fn [db workspace-id {:keys [body]}]
                  ;; The server's copy wins: read the account again.
                  (js/console.warn "workspace.update failed" (clj->js body))
                  (assoc db ::error {:workspace-id workspace-id :message (or (:message body) "Couldn't save the change.")})))

(flow/reg-sub ::error ::error)

(defn update-active-workspace
  "Changes the active workspace's name and/or data. Original: pG."
  [db {:keys [name data]}]
  (let [w (flow/sub db :workspace.state.get/active-workspace-id)]
    (-> (update-local-workspace (dissoc db ::error) {:workspace-id w :name name :data data})
        (api/request {:action "workspace.update" :params (cond-> {:workspace-id w} name (assoc :name name) data (assoc :data data))}
                     nil
                     #(flow/dispatch ::update-failed w %)))))

(flow/reg-event ::update-active-workspace update-active-workspace)

(flow/reg-event ::toggle-admin-only-invites
                ;; Original: bgc.
                (fn [db]
                  (let [admin-only? (= "admin" (flow/sub db :workspace.state.get/workspace-data [:allow-invites]))]
                    (update-active-workspace db {:data {:allow-invites (if admin-only? "all" "admin")}}))))

(flow/reg-event ::toggle-attachments
                ;; Original: dgc.
                (fn [db]
                  (let [on? (flow/sub db :workspace.state.get/attachments-enabled?)]
                    (update-active-workspace db {:data {:attachments {:enabled? (not on?)}}}))))

(flow/reg-event ::toggle-external-sharing
                ;; Whether boards may be shared with people outside the workspace (no
                ;; guests, no share links when prevented).
                (fn [db]
                  (let [prevented? (flow/sub db :workspace.state.get/workspace-data [:prevent-external-sharing?])]
                    (update-active-workspace db {:data {:prevent-external-sharing? (not prevented?)}}))))
