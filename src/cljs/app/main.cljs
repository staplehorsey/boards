(ns app.main
  "Entry point. `boot` loads the saved library and starts the app."
  (:require [oauth.state]
            [oauth.views]
            [workspace.settings.state]
            [account.state.events]
            [icon.state :as icon-state]
            [app.api :as api]
            [app.boot :as boot]
            [app.offline.state :as offline]
            [app.modules]
            [app.root.views :as root]
            [app.server :as server]
            [desktop.links.views :as desktop-links]
            [app.version :as version]
            [app.version.state]
            [items.realtime.state :as realtime]
            [local.desktop :as desktop]
            [local.browser-boards :as browser-boards]
            [local.library :as library]
            [local.portability :as portability]
            [local.service-worker :as service-worker]
            [local.sync-views :as sync-views]
            [notifications.state]
            [local.tour :as tour]
            [parity.probe :as probe]
            [reagent.dom.client :as rdc]
            [red.content-size :as content-size]
            [red.router :as router]
            [workspace.state.get]
            [workspace.state.members]
            [items.state.pinlist]
            [items.state.select]
            [workspace.state.role-request]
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
    ;; A guest is not a member of the workspace and can't read its members.
    (when-not (flow/sub @flow/app-db :workspace.state.get/guest?)
      (flow/dispatch :workspace.state.members/load-members workspace-id)
      (flow/dispatch :workspace.state.members/load-stats workspace-id))))

(defn start! [saved]
  ;; Original order (zrm :default): router and offline state, app.api/init,
  ;; boot, account events, then the selected file's import refresh.
  (router/install!)
  (offline/watch!)
  (flow/dispatch :app.api/init)
  (flow/dispatch-sync ::boot/boot saved)
  (flow/dispatch :account.state.events/init)
  (icon-state/load-index!)
  (flow/dispatch :library.importer.state/attempt-refresh
                 {:file-id (flow/sub @flow/app-db :items.state.select/item-id)})
  (content-size/watch-viewport-size!)
  (load-workspace-data!)
  (library/mark-ready! saved)
  (library/watch-persistence!)
  (library/persist! @flow/app-db)
  (render!)
  (portability/install!)
  (desktop/install!)
  (tour/install!)
  (sync-views/install!)
  (browser-boards/after-local-start! saved)
  (probe/mark-ready!))

(defn- boot-local []
  (-> (service-worker/install!)
      (.then (fn [_] (library/load-initial-snapshot)))
      (.then start!)
      (.catch (fn [error]
                (set! (.-textContent (js/document.getElementById "root"))
                      (str "Could not open your local boards: " (.-message error)))
                (js/console.error error)))))

(defn start-server!
  "Starts the app on a server workspace (see app.server): as start!, with
  the items from the server and live sync in place of the local library."
  [{:keys [items] :as loaded}]
  (router/install!)
  (offline/watch!)
  (flow/dispatch :app.api/init)
  (flow/dispatch-sync ::boot/boot-server loaded)
  (flow/dispatch :account.state.events/init)
  (flow/dispatch :items.state.pinlist/load-favorites)
  (flow/dispatch :workspace.state.role-request/load-request)
  (icon-state/load-index!)
  (content-size/watch-viewport-size!)
  (load-workspace-data!)
  (flow/dispatch :notifications.state/start)
  (flow/dispatch :workspace.settings.state/start)
  ;; /oauth: an app asks to connect (oauth.state).
  (flow/dispatch :oauth.state/start)
  (server/watch-client-state!)
  (server/install-test-hooks!)
  (realtime/start! @flow/app-db items)
  (render!)
  (desktop-links/install!)
  (tour/install!)
  (when-not (:visitor? (:user @flow/app-db)) (browser-boards/offer-bring-in!))
  (probe/mark-ready!))

(defn- boot-server []
  ;; In server mode the server serves this client, so they only disagree when the
  ;; browser kept an old copy (its cache, the service worker): the update popup
  ;; then asks to reload, and can't be dismissed (app.version.state).
  (when (= :client-too-old (version/compatibility @api/server-config))
    (flow/dispatch :app.version.state/set-client-too-old (:version @api/server-config)))
  (-> (server/load!)
      (.then (fn [loaded]
               (if (server/browser-library? loaded)
                 ;; Someone without an account here, with boards of their own in this browser.
                 (do (browser-boards/start-here! @api/server-config) (boot-local))
                 (start-server! loaded))))
      (.catch (fn [error]
                (when-not (= 401 (:status error))
                  (set! (.-textContent (js/document.getElementById "root"))
                        (str "Could not open your boards: " (or (some-> error :body :message) (.-message error) error)))
                  (js/console.error error))))))

(defn boot []
  (probe/install!)
  (-> (api/detect-server!)
      (.then (fn [config] (if config (boot-server) (boot-local))))))

(defn ^:dev/after-load reload! [] (render!))
