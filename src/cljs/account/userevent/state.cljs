(ns account.userevent.state
  "Usage events. The original sends them to the analytics service (TLb); the
  local app has none, so tracking only shows up in the event trace.
  Original: AC (main.js:434814)."
  (:require [uni.flow :as flow]))

(flow/reg-event ::track (fn [db _event-type _props] db))
