(ns parity.probe
  "window.__parity: the observation API the differential harness
  (parity/run.mjs) reads from both builds. Enabled only with ?parity in the URL."
  (:require [local.library :as library]
            [uni.flow :as flow]))

(defonce ^:private events #js [])
(defonce ^:private ready (atom false))

(defn mark-ready! [] (reset! ready true))

(defn install! []
  (when (.has (js/URLSearchParams. js/location.search) "parity")
    (swap! flow/dispatch-listeners conj
           (fn [id] (.push events (if id (subs (str id) 1) "<anonymous>"))))
    (set! js/window.__parity
          #js {:impl "next"
               :events events
               :take (fn [] (let [taken (.slice events)] (set! (.-length events) 0) taken))
               :ready (fn [] (and @ready (some? (js/document.querySelector "#root > *"))))
               :document (fn [] (clj->js (library/snapshot @flow/app-db 0)))
               :stateKeys (fn [] (clj->js (map str (keys @flow/app-db))))
               :get (fn [path] (pr-str (get-in @flow/app-db (map keyword path))))})))
