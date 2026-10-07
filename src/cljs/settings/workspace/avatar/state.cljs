(ns settings.workspace.avatar.state
  "The workspace's avatar: a picture resized to 140×140, or removed.
  Original: settings.workspace.avatar.state (S$i, T$i, U$i,
  main.js:376504-376530), which uploads it and saves its URL; this server
  takes the small picture with workspace.update and serves it to the
  workspace's members."
  (:require [app.api :as api]
            [settings.account.photo.state :as photo]
            [uni.flow :as flow]
            [workspace.state.get]))

(flow/reg-sub ::error ::error)

(flow/reg-event ::update-avatar-url-success
                ;; Original: T$i.
                (fn [db workspace-id photo-url]
                  (update-in db [:user :workspaces]
                             (fn [wss] (mapv #(cond-> % (= workspace-id (:workspace-id %)) (assoc :photo-url photo-url)) wss)))))

(flow/reg-event ::failed (fn [db message] (assoc db ::error message)))

(flow/reg-event ::upload-success
                (fn [db workspace-id data-url]
                  (api/request (dissoc db ::error) {:action "workspace.update" :params {:workspace-id workspace-id :photo-url data-url}}
                               #(flow/dispatch ::update-avatar-url-success workspace-id (get-in % [:body :photo-url]))
                               #(flow/dispatch ::failed "Couldn't upload avatar, please try again"))))

(flow/reg-event ::update-avatar
                ;; Original: S$i.
                (fn [db ^js file]
                  (let [w (flow/sub db :workspace.state.get/active-workspace-id)]
                    (if (and file (re-find #"^image/" (or (.-type file) "")))
                      (-> (photo/resize! file)
                          (.then #(flow/dispatch ::upload-success w %))
                          (.catch #(flow/dispatch ::failed "Could not resize image")))
                      (flow/dispatch ::failed "That file isn't a picture.")))
                  db))

(flow/reg-event ::remove-avatar
                ;; Original: U$i (shown at once; put back when the server refuses).
                (fn [db]
                  (let [w (flow/sub db :workspace.state.get/active-workspace-id)
                        before (:photo-url (flow/sub db :workspace.state.get/active-workspace))]
                    (flow/dispatch ::update-avatar-url-success w nil)
                    (api/request db {:action "workspace.update" :params {:workspace-id w :remove-photo true}}
                                 nil
                                 (fn [_]
                                   (flow/dispatch ::update-avatar-url-success w before)
                                   (flow/dispatch ::failed "Couldn't remove avatar, please try again"))))))
