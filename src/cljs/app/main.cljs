(ns app.main
  "Entry point. `boot` loads the saved library and starts the app."
  (:require [app.boot :as boot]
            [app.modules]
            [app.root.views :as root]
            [local.backups :as backups]
            [local.library :as library]
            [local.service-worker :as service-worker]
            [parity.probe :as probe]
            [reagent.dom.client :as rdc]
            [red.content-size :as content-size]
            [uni.flow :as flow]))

(defonce ^:private react-root (atom nil))

(defn- render! []
  (let [r (or @react-root (reset! react-root (rdc/create-root (js/document.getElementById "root"))))]
    (rdc/render r [root/root])))

(defn start! [saved]
  (flow/dispatch-sync ::boot/boot saved)
  (content-size/watch-viewport-size!)
  (library/mark-ready! saved)
  (library/watch-persistence!)
  (library/persist! @flow/app-db)
  (render!)
  (backups/install!)
  (probe/mark-ready!))

(defn boot []
  (probe/install!)
  (-> (service-worker/install!)
      (.then (fn [_] (library/load-initial-snapshot)))
      (.then start!)
      (.catch (fn [error]
                (set! (.-textContent (js/document.getElementById "root"))
                      (str "Could not open your local boards: " (.-message error)))
                (js/console.error error)))))

(defn ^:dev/after-load reload! [] (render!))
