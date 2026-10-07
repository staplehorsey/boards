(ns local.desktop
  "The page side of the desktop app (desktop/, Electron): runs the commands
  of its native menus and imports the `.boards` files the operating system
  opens with it, shows the tab bar (desktop.tabs), and tells the main
  process what its menus can do now (back, forward, reopen…). Talks to the
  main process only through the preload bridge `window.boardsDesktop`
  (desktop/preload.cjs)."
  (:require [app.boot]
            [app.keyboard.views.help]
            [file.model :as file]
            [items.state :as items]
            [local.windows :as windows]
            [desktop.tabs.history.state]
            [desktop.tabs.state :as tabs]
            [desktop.tabs.views :as tabs-views]
            [items.state.select]
            [local.portability :as portability]
            [local.sample :as sample]
            [local.sync-views :as sync-views]
            [local.tour :as tour]
            [red.router :as router]
            [uni.flow :as flow]))

(defn- open-path-in-new-tab
  "A link the app opened in a new window (window.open, Open in new tab):
  a new tab instead."
  [url]
  (let [path (try (let [u (js/URL. url)] (str (.-pathname u) (.-search u))) (catch :default _ nil))]
    (when-let [route (some-> path router/url->route)]
      (flow/dispatch ::tabs/open-in-new-tab route true))))

(defn- run-command [command ^js payload]
  (case command
    "new-board" (flow/dispatch :app.boot/create-board "Untitled board")
    "import" (portability/import!)
    "export-library" (portability/export!)
    "export-current" (portability/export! (flow/sub @flow/app-db :items.state.select/item-id))
    "open-sample" (sample/open!)
    "show-tour" (tour/start!)
    "show-sync" (sync-views/show-sync!)
    "new-tab" (flow/dispatch ::tabs/new-tab)
    "close-tab" (flow/dispatch ::tabs/close-active-tab)
    "reopen-tabs" (flow/dispatch ::tabs/reopen-last-closed-tabs)
    "next-tab" (flow/dispatch ::tabs/show-next-tab)
    "previous-tab" (flow/dispatch ::tabs/show-previous-tab)
    "select-tab" (if (= 9 payload) (flow/dispatch ::tabs/select-last-tab) (flow/dispatch ::tabs/select-tab-n payload))
    "keyboard-shortcuts" (flow/dispatch :app.keyboard.views.help/toggle)
    "back" (flow/dispatch ::tabs/back)
    "forward" (flow/dispatch ::tabs/forward)
    "open-in-new-tab" (open-path-in-new-tab payload)
    "open-file" (-> (portability/import-bytes! (.-data payload))
                    (.catch #(.showMessage (portability/bridge)
                                           (str "Could not import " (.-name payload) ": " (.-message %)))))
    (js/console.warn "Unknown desktop command" command)))

(defn- menu-state [db]
  {:canCreateTab (tabs/can-create-tab? db)
   :multipleTabs (tabs/multiple-tabs? db)
   :canReopenTabs (flow/sub db ::tabs/can-reopen-tabs?)
   :multipleTabsToReopen (flow/sub db :desktop.tabs.history.state/multiple-tabs-to-reopen?)
   :canGoBack (flow/sub db ::tabs/back-button-enabled?)
   :canGoForward (flow/sub db ::tabs/forward-button-enabled?)
   ;; View's zoom items say Larger/Smaller Text on a doc.
   :fileType (some-> (items/get-item db (:items.state.select/selected-item-id db)) file/file-type name)})

(defn- watch-menu-state!
  "Sends the menus' state to the main process when it changes."
  [^js bridge]
  (let [last-sent (atom nil)
        send! (fn [db]
                (let [s (menu-state db)]
                  (when (not= s @last-sent)
                    (reset! last-sent s)
                    (when (.-setMenuState bridge) (.setMenuState bridge (clj->js s))))))]
    (send! @flow/app-db)
    (add-watch flow/app-db ::menu-state
               (fn [_ _ old new]
                 (when (or (not (identical? (:desktop.tabs.state/root old) (:desktop.tabs.state/root new)))
                           (not= (:items.state.select/selected-item-id old) (:items.state.select/selected-item-id new))
                           (not (identical? (:desktop.tabs.history.state/root old) (:desktop.tabs.history.state/root new))))
                   (send! new))))))

(defn install!
  "Listens for the desktop app's commands and shows the tab bar, when
  running there."
  []
  (when-let [bridge (portability/bridge)]
    (tabs-views/install!)
    (windows/install!)
    (.onCommand bridge run-command)
    (watch-menu-state! bridge)
    (.ready bridge)))
