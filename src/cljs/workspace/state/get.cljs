(ns workspace.state.get
  (:require [uni.flow :as flow]))

(defn active-workspace-id [db] (:active-workspace-id db))
(flow/reg-sub ::active-workspace-id active-workspace-id)
