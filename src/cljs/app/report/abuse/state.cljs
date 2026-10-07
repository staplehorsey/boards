(ns app.report.abuse.state
  "Reporting the content shown (abuse): a description, sent with
  items.report-abuse for the selected item, then a thank-you modal.
  Original: app.report.abuse.state (Ade … Lde, main.js:233313-233348)."
  (:require [account.userevent.state :as userevent]
            [app.api :as api]
            [app.root.state :as root]
            [items.state.select]
            [uni.flow :as flow]))

(defn show-report-modal
  "Original: Ade. `on-cancel` is what Cancel does (back to the chooser)."
  [db {:keys [on-cancel]}]
  (-> (root/set-modal-view db ::report-modal {:on-cancel on-cancel})
      (userevent/track :help-menu {:type :open-abuse-report})))

(flow/reg-event ::show-report-modal show-report-modal)

(flow/reg-event ::close-report-modal
                ;; Original: Cde.
                (fn [db] (root/close-modal (update db :report dissoc :abuse))))

(flow/reg-event ::set-description
                ;; Original: Dde.
                (fn [db description] (assoc-in db [:report :abuse :description] description)))

(flow/reg-sub ::abuse-report (fn [db] (get-in db [:report :abuse])))
(flow/reg-sub ::description :description [::abuse-report])
(flow/reg-sub ::submitting? :submitting? [::abuse-report])
(flow/reg-sub ::error :error [::abuse-report])

(flow/reg-event ::submit-success
                ;; Original: Kde.
                (fn [db]
                  (-> (root/set-modal-view (update db :report dissoc :abuse) ::success-modal)
                      (userevent/track :help-menu {:type :submit-abuse-report}))))

(flow/reg-event ::submit-failed
                (fn [db message]
                  (update-in db [:report :abuse] assoc :submitting? false :error message)))

(defn submit
  "Sends the report about the selected item. Original: Lde (the item's
  password is for items opened through a password link; this client opens
  those through the server's share page, which remembers the visit)."
  [db]
  (let [item-id (flow/sub db :items.state.select/item-id)
        description (flow/sub db ::description)]
    (-> (update-in db [:report :abuse] assoc :submitting? true :error nil)
        (api/request {:action "items.report-abuse" :params {:parent-id item-id :description description}}
                     #(flow/dispatch ::submit-success)
                     (fn [reply]
                       (flow/dispatch ::submit-failed
                                      (or (some-> reply :body :message) "Sorry, the report couldn't be sent.")))))))

(flow/reg-event ::submit submit)
