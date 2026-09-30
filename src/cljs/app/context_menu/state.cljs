(ns app.context-menu.state
  (:require [uni.flow :as flow]))

(flow/reg-sub ::root (fn [db] (get db ::root)))
(flow/reg-sub ::menu :context-menu [::root])
