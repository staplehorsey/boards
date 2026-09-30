(ns notifications.state
  (:require [app.root.state]
            [red.content-size]
            [uni.flow :as flow]))

(flow/reg-sub ::notifications-bar-width (fn [mini?] (if mini? "100%" 360)) [:red.content-size/mini?])
(flow/reg-sub ::active? (fn [{:keys [root-view-id]}] (contains? #{:inbox :notification} root-view-id))
              {:root-view-id [:app.root.state/root-view-id]})
