(ns board.sidebar.templates.state
  "Original: pYg (main.js:312751)."
  (:require [uni.flow :as flow]))

;; The original's sidebar lists the templates service's gallery beside a new
;; board. Our templates are the user's own (template.state) and are browsed in
;; the template dialog, so there is no sidebar: the event leaves the db
;; unchanged.
(flow/reg-event ::show-sidebar-if-necessary (fn [db _vk] db))

(flow/reg-sub ::user-closed-sidebar-first-time? (fn [db] (get-in db [::root :user-closed-sidebar-first-time?])))

(defn set-user-closed-sidebar-first-time
  "Original: vYg."
  [db closed?]
  (assoc-in db [::root :user-closed-sidebar-first-time?] closed?))

(flow/reg-event ::set-user-closed-sidebar-first-time set-user-closed-sidebar-first-time)
