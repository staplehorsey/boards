(ns board.sidebar.templates.state
  "Original: pYg (main.js:312751)."
  (:require [uni.flow :as flow]))

;; A shim that changes nothing, kept so opening a board dispatches the original's
;; event. This is real behaviour we skip: the original's pYg opens the
;; templates sidebar (270 wide) beside a board when show-template-sidebar is on,
;; the board is empty and the user has not closed it before. The sidebar lists
;; the templates service's gallery, which we do not have; our templates are the
;; user's own (template.state) and are browsed in the template dialog.
(flow/reg-event ::show-sidebar-if-necessary (fn [db _vk] db))

(flow/reg-sub ::user-closed-sidebar-first-time? (fn [db] (get-in db [::root :user-closed-sidebar-first-time?])))

(defn set-user-closed-sidebar-first-time
  "Original: vYg."
  [db closed?]
  (assoc-in db [::root :user-closed-sidebar-first-time?] closed?))

(flow/reg-event ::set-user-closed-sidebar-first-time set-user-closed-sidebar-first-time)
