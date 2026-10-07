(ns app.report.state
  "The Report a problem chooser: report an issue (a bug) or the content
  shown (abuse). Original: app.report.state (Ode, Pde, main.js:233349) and
  Tde, the help menu row that opens the right report."
  (:require [account.userevent.state :as userevent]
            [app.api]
            [app.report.abuse.state]
            [app.report.bug.state]
            [app.root.state :as root]
            [items.state.select]
            [workspace.state.get]
            [uni.flow :as flow]))

(defn show-report-modal
  "Original: Ode."
  [db]
  (-> (root/set-modal-view db ::report)
      (userevent/track :help-menu {:type :open-report})))

(flow/reg-event ::show-report-modal show-report-modal)

(flow/reg-event ::close-report-modal
                ;; Original: Pde.
                (fn [db] (root/close-modal db)))

(defn report-entry
  "The help menu's report row {:title :icon :event}: Report abuse when
  signed out, Report... (the chooser) on an item from another workspace
  (shared with you), else Report an issue. Original: Tde."
  [db]
  (let [item (flow/sub db :items.state.select/item)
        ;; Items load as owned (items.sync.wire); what a guest opens is from another workspace.
        owned? (and (:owned? item) (not (:guest (flow/sub db :workspace.state.get/active-workspace))))]
    (cond
      (not (flow/sub db :app.api/logged-in?))
      {:title "Report abuse" :icon :flag-20 :event [:app.report.abuse.state/show-report-modal {}]}

      (and (not owned?) (flow/sub db :items.state.select/item-id))
      {:title "Report..." :icon :flag-outline-40 :event [::show-report-modal]}

      :else
      {:title "Report an issue" :icon :bug-20 :event [:app.report.bug.state/show-report-bug-modal]})))

(flow/reg-sub ::report-entry report-entry)
