(ns debug.sidebar.state
  "The internal debug sidebar (a staff feature, off locally)."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::debug? (constantly false))
(flow/reg-sub ::open? (fn [db] (boolean (::sidebar-open? db))))
(flow/reg-sub ::current-sidebar-width
              (fn [{:keys [debug? open?]}] (if (and debug? open?) 400 0))
              {:debug? [::debug?] :open? [::open?]})
