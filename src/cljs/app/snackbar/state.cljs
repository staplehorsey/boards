(ns app.snackbar.state
  "Queued snackbar notifications; the first is shown."
  (:require [uni.flow :as flow]))

;; TODO(port): show/hide events (app.snackbar.state in the original).
(flow/reg-sub ::current-snackbar (fn [db] (first (::snackbars db))))
