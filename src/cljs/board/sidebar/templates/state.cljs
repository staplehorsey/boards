(ns board.sidebar.templates.state
  "Original: pYg (main.js:312751)."
  (:require [uni.flow :as flow]))

;; TODO(port): the template sidebar for new boards (behind the user's
;; :show-template-sidebar setting and several checks); the local app doesn't
;; show it, so the event leaves the db unchanged.
(flow/reg-event ::show-sidebar-if-necessary (fn [db _vk] db))

(flow/reg-sub ::user-closed-sidebar-first-time? (fn [db] (get-in db [::root :user-closed-sidebar-first-time?])))

(defn set-user-closed-sidebar-first-time
  "Original: vYg."
  [db closed?]
  (assoc-in db [::root :user-closed-sidebar-first-time?] closed?))

(flow/reg-event ::set-user-closed-sidebar-first-time set-user-closed-sidebar-first-time)
