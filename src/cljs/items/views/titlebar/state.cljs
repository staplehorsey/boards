(ns items.views.titlebar.state
  "Original: KAg (main.js:304365)."
  (:require [navbar.state]
            [notifications.state]
            [red.platform :as platform]
            [uni.flow :as flow]
            [workspace.state.get]))

;; The reveal button in the titlebar shows the sidebar icon while the sidebar is
;; not pinned open. Notifications hide it, unless the workspace is locked, and
;; the desktop app never shows it.
(flow/reg-sub ::show-reveal-btn?
              (fn [{:keys [notifications-visible? workspace-locked? pinned-navbar-visible?]}]
                (and (not platform/desktop-app?)
                     (if (or (not notifications-visible?) workspace-locked?)
                       (not pinned-navbar-visible?)
                       false)))
              {:notifications-visible? [:notifications.state/active?]
               :workspace-locked? [:workspace.state.get/workspace-locked?]
               :pinned-navbar-visible? [:navbar.state/pinned-navbar-visible?]})
