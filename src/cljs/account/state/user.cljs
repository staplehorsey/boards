(ns account.state.user
  (:require [uni.flow :as flow]))

(flow/reg-sub ::user :user)
(flow/reg-sub ::user-id :user-id [::user])
