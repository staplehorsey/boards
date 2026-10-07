(ns account.state.invitations
  "Invitations to the account's emails, joined or declined from the
  workspace menu without the link; and leaving a workspace from it.
  (account.list-invitations, account.accept-invitation,
  account.decline-invitation, workspace.remove-member.)"
  (:require [app.api :as api]
            [app.root.state :as root]
            [app.server :as server]
            [app.snackbar.state :as snackbar]
            [uni.flow :as flow]))

(flow/reg-sub ::invitations ::invitations)

(flow/reg-event ::load-success (fn [db {:keys [status body]}] (assoc db ::invitations (if (= 200 status) (vec body) []))))

(flow/reg-event ::load
                (fn [db]
                  (if (api/server-mode?)
                    (api/request db {:action "account.list-invitations" :params {}}
                                 #(flow/dispatch ::load-success %)
                                 #(flow/dispatch ::load-success %))
                    db)))

(flow/reg-event ::accept-res
                (fn [db workspace-id {:keys [status body]}]
                  (if (= 200 status)
                    (do (server/switch-workspace! workspace-id) db)
                    (snackbar/show-error db {:title (or (:message body) "Couldn't join the workspace.")}))))

(flow/reg-event ::accept
                (fn [db {:keys [invitation-id workspace-id]}]
                  (api/request db {:action "account.accept-invitation" :params {:invitation-id invitation-id}}
                               #(flow/dispatch ::accept-res workspace-id %)
                               #(flow/dispatch ::accept-res workspace-id %))))

(flow/reg-event ::decline
                (fn [db invitation-id]
                  (-> (update db ::invitations (fn [is] (filterv #(not= invitation-id (:invitation-id %)) is)))
                      (api/request {:action "account.decline-invitation" :params {:invitation-id invitation-id}} nil nil))))

;; ---------------------------------------------------------------------------
;; Leaving a workspace

(flow/reg-sub ::leave ::leave)

(flow/reg-event ::ask-leave
                (fn [db workspace] (-> (assoc db ::leave {:workspace workspace}) (root/set-modal-view ::leave))))

(flow/reg-event ::cancel-leave (fn [db] (-> (dissoc db ::leave) (root/set-modal-view nil))))

(flow/reg-event ::leave-res
                (fn [db workspace-id {:keys [status body]}]
                  (if (= 200 status)
                    ;; On to another workspace (one is made for someone who has none left).
                    (let [other (some #(when (and (not (:guest %)) (not= workspace-id (:workspace-id %))) %)
                                      (get-in db [:user :workspaces]))]
                      (if other
                        (server/switch-workspace! (:workspace-id other))
                        (js/location.assign "/"))
                      db)
                    (assoc-in db [::leave :error] (or (:message body) "Couldn't leave the workspace.")))))

(flow/reg-event ::leave
                (fn [db]
                  (let [w (get-in db [::leave :workspace :workspace-id])]
                    (-> (assoc-in db [::leave :busy?] true)
                        (api/request {:action "workspace.remove-member" :params {:workspace-id w :user-id (get-in db [:user :user-id])}}
                                     #(flow/dispatch ::leave-res w %)
                                     #(flow/dispatch ::leave-res w %))))))
