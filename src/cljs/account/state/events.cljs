(ns account.state.events
  "Original: gHe (main.js:249499)."
  (:require [uni.flow :as flow]))

;; TODO(port): when logged in the original then watches account events from
;; the server (watch-account-events); the local app has no server.
(flow/reg-event ::init (fn [db] db))
