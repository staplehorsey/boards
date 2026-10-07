(ns local.desktop
  "The page side of the desktop app (desktop/, Electron): runs the commands
  of its native menus and imports the `.boards` files the operating system
  opens with it. Talks to the main process only through the preload bridge
  `window.boardsDesktop` (desktop/preload.cjs)."
  (:require [app.boot]
            [items.state.select]
            [local.portability :as portability]
            [local.sample :as sample]
            [local.sync-views :as sync-views]
            [local.tour :as tour]
            [uni.flow :as flow]))

(defn- run-command [command ^js payload]
  (case command
    "new-board" (flow/dispatch :app.boot/create-board "Untitled board")
    "import" (portability/import!)
    "export-library" (portability/export!)
    "export-current" (portability/export! (flow/sub @flow/app-db :items.state.select/item-id))
    "open-sample" (sample/open!)
    "show-tour" (tour/start!)
    "show-sync" (sync-views/show-sync!)
    "open-file" (-> (portability/import-bytes! (.-data payload))
                    (.catch #(.showMessage (portability/bridge)
                                           (str "Could not import " (.-name payload) ": " (.-message %)))))
    (js/console.warn "Unknown desktop command" command)))

(defn install!
  "Listens for the desktop app's commands, when running there."
  []
  (when-let [bridge (portability/bridge)]
    (.onCommand bridge run-command)
    (.ready bridge)))
