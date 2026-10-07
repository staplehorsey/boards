(ns settings.uploads.state
  "The workspace's largest uploaded files and its storage use, for the
  Uploads settings. Original: settings.uploads.state (D$i … K$i,
  main.js:376323-376350, attachment.top-list)."
  (:require [app.api :as api]
            [uni.flow :as flow]
            [workspace.state.get]))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::fetching? :fetching? [::root])
(flow/reg-sub ::attachments :attachments [::root])
(flow/reg-sub ::usage (fn [root] (select-keys root [:used :limit])) [::root])

(flow/reg-event ::set-fetching (fn [db on?] (assoc-in db [::root :fetching?] on?)))

(flow/reg-event ::on-request-success
                (fn [db {{:keys [attachments used limit]} :body}]
                  (assoc db ::root {:fetching? false :attachments attachments :used used :limit limit})))

(flow/reg-event ::request-attachment-details
                ;; Original: K$i.
                (fn [db]
                  (-> (assoc db ::root {:fetching? true :attachments nil})
                      (api/request {:action "attachment.top-list"
                                    :params {:workspace-id (flow/sub db :workspace.state.get/active-workspace-id)}}
                                   #(flow/dispatch ::on-request-success %)
                                   #(flow/dispatch ::set-fetching false)))))
