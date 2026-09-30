(ns items.views.titlebar.state
  "Original: KAg (main.js:304365)."
  (:require [navbar.state]
            [uni.flow :as flow]))

;; The reveal button in the titlebar shows the sidebar icon while the sidebar is
;; not pinned open.
;; TODO(port): the original hides it while notifications are visible (unless the
;; workspace is locked).
(flow/reg-sub ::show-reveal-btn? not [:navbar.state/pinned-navbar-visible?])
