(ns app.contextbar.state
  "Which context bar overflow menu is open. Original: app.contextbar.state
  (mff, nff; main.js:254778-254782, 467457)."
  (:require [uni.flow :as flow]))

(flow/reg-event ::set-overflow-menu (fn [db menu] (assoc db ::overflow-menu menu)))
(flow/reg-sub ::overflow-menu ::overflow-menu)
