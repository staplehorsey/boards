(ns account.state.joinable-workspaces
  "Workspaces the user's email domain may join (a workspace admin added the
  domain for joining and verified it), with a few of their members' photos,
  and joining one. Original: account.state.joinable-workspaces
  (main.js:243480-243510, 462430-462462)."
  (:require [app.api :as api]
            [app.server :as server]
            [uni.flow :as flow]))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::joinable-workspaces :joinable-workspaces [::root])
(flow/reg-sub ::joinable-workspaces-loading? :loading? [::root])
(flow/reg-sub ::joinable-workspaces-loaded? some? [::joinable-workspaces])
(flow/reg-sub ::any-joinable-workspaces? (comp boolean seq) [::joinable-workspaces])
(flow/reg-sub ::member-photos (fn [root workspace-id] (get-in root [:photos workspace-id])) [::root])

(flow/reg-event ::teardown (fn [db] (dissoc db ::root)))

(flow/reg-event ::load-joinable-workspace-member-photos-success
                (fn [db workspace-id {:keys [body]}] (assoc-in db [::root :photos workspace-id] body)))

(flow/reg-event ::load-joinable-workspace-member-photos
                (fn [db workspace-id]
                  (api/request db {:action "workspace.list-joinable-member-photos" :params {:workspace-id workspace-id}}
                               #(flow/dispatch ::load-joinable-workspace-member-photos-success workspace-id %)
                               nil)))

(flow/reg-event ::load-joinable-workspaces-success
                (fn [db {:keys [body]}]
                  (doseq [{:keys [workspace-id]} body]
                    (flow/dispatch ::load-joinable-workspace-member-photos workspace-id))
                  (update db ::root assoc :loading? false :joinable-workspaces (vec body))))

(flow/reg-event ::load-joinable-workspaces
                (fn [db]
                  (if (api/server-mode?)
                    (-> (assoc-in db [::root :loading?] true)
                        (api/request {:action "workspace.list-domain-joinable" :params {}}
                                     #(flow/dispatch ::load-joinable-workspaces-success %)
                                     #(flow/dispatch ::load-joinable-workspaces-success {:body []})))
                    db)))

(flow/reg-event ::join-workspace-success
                ;; Opens the workspace just joined.
                (fn [db workspace-id {:keys [status body]}]
                  (if (= 200 status)
                    (do (server/switch-workspace! workspace-id) db)
                    (update db ::root assoc :error (or (:message body) "Couldn't join the workspace.")
                            :pending (disj (get-in db [::root :pending] #{}) workspace-id)))))

(flow/reg-sub ::error :error [::root])
(flow/reg-sub ::pending? (fn [root workspace-id] (contains? (:pending root) workspace-id)) [::root])

(flow/reg-event ::join-workspace
                (fn [db workspace-id]
                  (-> (update-in db [::root :pending] (fnil conj #{}) workspace-id)
                      (api/request {:action "workspace.join-by-domain" :params {:workspace-id workspace-id}}
                                   #(flow/dispatch ::join-workspace-success workspace-id %)
                                   #(flow/dispatch ::join-workspace-success workspace-id %)))))
