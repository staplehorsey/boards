(ns app.commands
  "The app-wide commands of the command menu. Renders no DOM. Original: Nre
  (main.js:243985), qKe (main.js:244578), ane, and the help commands hre … mre
  (main.js:462409-462415).
  TODO(port): new docs (lane A), Go to Teams, the Preferences, Account, Workspace and Manage
  people pages (the reference build shows no page for them locally), Switch workspace and Log
  out (one local workspace, no account), the debug commands and spelling settings (hEe)."
  (:require [app.pane.layout.state]
            [color-mode.state]
            [command.cmd.help]
            [command.registry :as registry]
            [items.new.modal.state]
            [items.new.state.actions]
            [items.state :as items]
            [items.url]
            [red.router]
            [search.views]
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
      :on-invoke-event [:items.new.state.actions/new-folder {:parent-id parent-id}]}
     {:id :new-tabbed-folder :title "Create new tabbed folder" :icon :folder-outline-tabbed-20 :category :workspace
      :on-invoke-event [:items.new.state.actions/new-tabbed-folder {:parent-id parent-id}]}
     ;; Opens the template browser (lane G's dialog) like the modal's "From template…".
     {:id :new-from-template :title "Create new from template…" :icon :template-20 :category :workspace
      :on-invoke-event [:items.new.modal.state/go-to-template-screen {:parent-id parent-id}]}]))

(flow/reg-event ::go-to-item
                ;; Opens an item (go up, Private, Trash). Original: the route events of Z7d, d8d and Keb.
                (fn [db item-id]
                  (if-let [item (items/get-item db item-id)]
                    (flow/dispatch-next db :red.router/go (flow/sub db :items.url/labeled-route item))
                    db)))

(defn- navigation-commands
  "Original: Nre (main.js:243994): Search workspace…, Go up, Go to Recent, Private and Trash. Teams,
  Shared with me and the settings pages need accounts and teams the local library doesn't have."
  []
  (let [workspace (<sub :workspace.state.get/active-workspace)
        item (<sub :app.pane.layout.state/active-item)
        parent-id (:parent-id item)
        parent (when parent-id (<sub :items.state/item parent-id))]
    [{:id :search-everything :title "Search workspace…" :icon :search-20 :shortcut "defmod-j" :category :workspace
      :keywords ["find" "everything"] :on-invoke-fn search.views/toggle!}
     {:id :go-up :title "Go up" :icon :chevron-up-20 :shortcut "alt-esc" :category :workspace
      :disabled? (not (and parent (not= :workspace (:item-type parent))))
      :on-invoke-event [::go-to-item parent-id]}
     {:id :go-to-recent :title "Go to Recent" :icon :clock-20 :category :workspace
      :on-invoke-event [:red.router/go [:items.routes/->recent {}]]}
     {:id :go-to-private :title "Go to Private" :icon :lock-outline-20 :category :workspace
      :disabled? (nil? (:private-section-id workspace))
      :on-invoke-event [::go-to-item (:private-section-id workspace)]}
     {:id :go-to-trash :title "Go to Trash" :icon :delete-outline-20 :category :workspace
      :disabled? (nil? (:trash-id workspace))
      :on-invoke-event [::go-to-item (:trash-id workspace)]}]))

(defn- commands* []
  (let [current (<sub :color-mode.state/color-mode)
        options (<sub :color-mode.state/color-mode-options)]
    [registry/commands (vec (concat help-commands (color-mode-commands current options) (navigation-commands) (new-item-commands)))]))

(defn app-commands [] [commands*])
