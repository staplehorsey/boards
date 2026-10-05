(ns account.userevent.state
  "Usage events. The original sends them to the analytics service (TLb); the
  local app has none, so tracking only shows up in the event trace.
  Original: AC (main.js:434814)."
  (:require [uni.flow :as flow]))

(defn track
  "Records a usage event from inside another event handler: nothing to send
  locally. Original: AC."
  [db _event-type _props]
  db)

(flow/reg-event ::track track)

(flow/reg-event ::track-page-modal
                ;; Original: the :view-modal usage event.
                (fn [db modal-id] (track db :view-modal {:modal-id (name modal-id)})))
