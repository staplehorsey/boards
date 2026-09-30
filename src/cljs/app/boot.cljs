(ns app.boot
  "Application startup: builds the initial app-db from the saved library and
  opens the selected board (or creates the first one)."
  (:require [local.library :as library]
            [uni.flow :as flow]))

(defn boot
  "`saved` is the persisted library snapshot (a JS object) or nil."
  [db saved]
  (-> db
      (library/initial-db saved)))

(flow/reg-event ::boot boot)
