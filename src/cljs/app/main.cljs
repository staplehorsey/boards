(ns app.main
  "Entry point. `boot` loads the saved library and starts the app."
  (:require [account.state.events]
            [app.api]
            [app.boot :as boot]
            [app.offline.state :as offline]
            [app.modules]
            [app.root.views :as root]
            [local.backups :as backups]
            [local.desktop :as desktop]
            [local.library :as library]
            [local.portability :as portability]
            [local.service-worker :as service-worker]
            [parity.probe :as probe]
            [reagent.dom.client :as rdc]
            [red.content-size :as content-size]
            [red.router :as router]
            [workspace.state.get]
            [workspace.state.members]
            [items.state.select]
            [library.importer.state]
            [uni.flow :as flow]))

(defonce ^:private react-root (atom nil))

(defn- render! []
  (let [r (or @react-root (reset! react-root (rdc/create-root (js/document.getElementById "root"))))]
    (rdc/render r [root/root])))

(defn- load-workspace-data!
  "Members, member stats and teams of the active workspace. The original loads
  them lazily from the subscriptions that read them (mTb, Xgc, main.js:199096,
  207977); they are loaded up front here, in the same order."
  []
  (let [workspace-id (flow/sub @flow/app-db :workspace.state.get/active-workspace-id)]
    (flow/dispatch :workspace.state.members/load-members workspace-id)
    (flow/dispatch :workspace.state.members/load-stats workspace-id)))

(defn start! [saved]
  ;; Original order (zrm :default): router and offline state, app.api/init,
  ;; boot, account events, then the selected file's import refresh.
  (router/install!)
  (offline/watch!)
  (flow/dispatch :app.api/init)
  (flow/dispatch-sync ::boot/boot saved)
  (flow/dispatch :account.state.events/init)
  (flow/dispatch :library.importer.state/attempt-refresh
                 {:file-id (flow/sub @flow/app-db :items.state.select/item-id)})
  (content-size/watch-viewport-size!)
  (load-workspace-data!)
  (library/mark-ready! saved)
  (library/watch-persistence!)
  (library/persist! @flow/app-db)
  (render!)
  (backups/install!)
  (portability/install!)
  (desktop/install!)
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
