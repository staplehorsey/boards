(ns library.importer.state
  "Refreshing a board imported from another service. Original: kqh (main.js:496613)."
  (:require [uni.flow :as flow]))

;; TODO(port): imports (the local app has no import service, so there is
;; nothing to refresh).
(flow/reg-event ::attempt-refresh (fn [db _opts] db))
