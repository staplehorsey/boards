(ns app.offline.state
  "Whether the browser is offline. Original: a3a (main.js:182629)."
  (:require [red.hooks :as hooks]
            [uni.flow :as flow]))

(flow/reg-sub ::offline? ::offline)

(defn set-app-offline [db offline?]
  (let [was-offline? (true? (::offline db))
        db (assoc db ::offline offline?)]
    (if (and was-offline? (false? offline?))
      (hooks/apply-hooks db ::came-online)
      db)))

(flow/reg-event ::set-app-offline set-app-offline)

(defn watch!
  "Records the online state now and on every change."
  []
  (flow/dispatch ::set-app-offline (not (.-onLine js/navigator)))
  (.addEventListener js/window "online" #(flow/dispatch ::set-app-offline false))
  (.addEventListener js/window "offline" #(flow/dispatch ::set-app-offline true)))
