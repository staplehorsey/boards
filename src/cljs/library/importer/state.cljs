(ns library.importer.state
  "Refreshing a board imported from another service. Original: kqh (main.js:496613)."
  (:require [uni.flow :as flow]))

;; Nothing to refresh: boards imported from another service (the original's
;; import service) don't exist here; our imports (.boards files) are copies.
(flow/reg-event ::attempt-refresh (fn [db _opts] db))
