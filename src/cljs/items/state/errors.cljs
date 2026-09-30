(ns items.state.errors
  "Items that failed to load, by item id."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::item-loading-error (fn [errors item-id] (get errors item-id)) [::root])
