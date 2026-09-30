(ns app.api
  "Account session state. The local library is always logged in."
  (:require [uni.flow :as flow]))

(defn logged-in? [db] (:logged-in? db))
(flow/reg-sub ::logged-in? logged-in?)
