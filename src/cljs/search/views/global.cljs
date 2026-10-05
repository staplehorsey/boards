(ns search.views.global
  "Original: search.views.global."
  (:require [uni.flow :as flow]))

;; Gives the keys back to the page once the search closes (the original refocuses the content).
(flow/reg-event ::restore-content-focus (fn [db] db))
