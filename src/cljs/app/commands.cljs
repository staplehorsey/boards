(ns app.commands
  "The app-wide commands of the command menu. Renders no DOM. Original: Nre
  (main.js:243985), qKe (main.js:244578), ane, and the help commands hre … mre
  (main.js:462409-462415).
  TODO(port): searching the workspace, new docs, tabbed folders and from a
  template, going up or to Private, Trash and Teams, the settings pages,
  people and workspaces (they need the server, accounts or the search), the
  debug commands, and spelling (hEe)."
  (:require [app.pane.layout.state]
            [color-mode.state]
            [command.cmd.help]
            [command.registry :as registry]
            [items.new.state.actions]
            [items.state.access :as access]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]))

(def ^:private help-commands
  "Original: hre, ire, jre, mre."
  [{:id :product-updates :title "Releases" :icon :megaphone-20 :category :help
    :on-invoke-event [:command.cmd.help/open-product-updates]}
   {:id :go-to-x :title "@boards" :icon :twitter-20 :category :help
    :on-invoke-event [:command.cmd.help/open-help-url "https://x.com/boards"]}
   {:id :go-to-linkedin :title "LinkedIn" :icon :linkedin-20 :category :help
    :on-invoke-event [:command.cmd.help/open-help-url "https://www.linkedin.com/company/boards/"]}
   ;; The contact form (kre) and the bug report (lre) need the server.
   {:id :download-desktop-app :title command.cmd.help/download-title :icon :download-app-20 :category :help
    :hidden? false :on-invoke-event [:command.cmd.help/open-download-desktop-app]}])

(def ^:private color-mode-ids
  "Original: Zme."
  {:whimsy :interface-color-mode-whimsy :light :interface-color-mode-light :dark :interface-color-mode-dark
   :system :interface-color-mode-system})

(defn- color-mode-commands
  "Original: ane."
  [current options]
  (for [{:keys [label value]} options]
    {:id (get color-mode-ids value) :title (str label " color mode") :icon (when (= value current) :check-2-20)
     :category :interface-color-mode :on-invoke-event [:color-mode.state/set-color-mode value]}))

(defn- new-item-commands
  "Original: qKe."
  []
  (let [item (<sub :app.pane.layout.state/active-item)
        container? (and (contains? #{:folder :multipage} (:item-type item))
                        (<sub ::access/can-write-content? (:item-id item)))
        parent-id (if container? (:item-id item) (:private-section-id (<sub :workspace.state.get/active-workspace)))]
    [{:id :new-board :title "Create new board" :icon :file-outline-board-20 :shortcut "alt-defmod-n"
      :category :workspace :on-invoke-event [:items.new.state.actions/new-board {:parent-id parent-id}]}
     {:id :new-folder :title "Create new folder" :icon :folder-outline-20 :category :workspace
      :on-invoke-event [:items.new.state.actions/new-folder {:parent-id parent-id}]}]))

(defn- commands* []
  (let [current (<sub :color-mode.state/color-mode)
        options (<sub :color-mode.state/color-mode-options)]
    [registry/commands (vec (concat help-commands (color-mode-commands current options) (new-item-commands)))]))

(defn app-commands [] [commands*])
