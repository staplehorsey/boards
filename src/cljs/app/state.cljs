(ns app.state
  "App-wide state subs. Original: app.state."
  (:require [red.content-size]
            [uni.flow :as flow]))

(defn- sidebar-width
  "A fifth of the window's width, between 230 and 300. Original: PPb."
  [{:keys [width]}]
  (-> (js/Math.round (* 0.2 (or width 0))) (max 230) (min 300)))

(flow/reg-sub ::sidebar-width sidebar-width [:red.content-size/viewport-size])
