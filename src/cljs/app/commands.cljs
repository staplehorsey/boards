(ns app.commands
  "The app-wide commands of the command menu. Renders no DOM. Original: Nre
  (main.js:243985), qKe (main.js:244578), ane, and the help commands hre … mre
  (main.js:462409-462415).
  The workspace commands (settings, people, billing, new workspace, Switch workspace, Log out)
  exist only with a server (`server-commands`): the local library has one workspace and no
  account, and the reference build shows none there. Preferences and Account settings open
  pages the local reference doesn't show, and the debug commands need the debug feature.
  The new-item commands include Create new doc; the spelling commands (hEe) are
  Check spelling, Spelling settings and a language each."
  (:require [ai.chat.state]
            [app.report.bug.state]
            [app.api :as api]
            [app.pane.layout.state]
            [app.server :as server]
            [workspace.settings.state]
            [color-mode.state]
            [debug.sidebar.state]
            [command.cmd.help]
            [command.registry :as registry]
            [items.new.modal.state]
            [items.new.state.actions]
            [editor.spelling.packs :as packs]
            [editor.spelling.settings]
            [editor.spelling.state :as spelling]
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
   ;; The contact form (kre) needs the hosted help desk; the bug report (lre) is `report-command`.
   {:id :download-desktop-app :title command.cmd.help/download-title :icon :download-app-20 :category :help
    :hidden? false :on-invoke-event [:command.cmd.help/open-download-desktop-app]}])

(def ^:private report-command
  "Report an issue… (with a server). Original: lre."
  {:id :report-bug :title "Report an issue…" :icon :alert-triangle-20 :category :help
   :aliases ["feedback" "bug" "feature request"] :when :kb-pred/logged-in
   :on-invoke-event [:app.report.bug.state/show-report-bug-modal]})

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
     {:id :new-doc :title "Create new doc" :icon :file-doc-outline-2-20 :category :workspace
      :on-invoke-event [:items.new.state.actions/new-doc {:parent-id parent-id}]}
     {:id :new-folder :title "Create new folder" :icon :folder-outline-20 :category :workspace
      :on-invoke-event [:items.new.state.actions/new-folder {:parent-id parent-id}]}
     {:id :new-tabbed-folder :title "Create new tabbed folder" :icon :folder-outline-tabbed-20 :category :workspace
      :on-invoke-event [:items.new.state.actions/new-tabbed-folder {:parent-id parent-id}]}
     ;; Opens the template browser like the modal's "From template…".
     {:id :new-from-template :title "Create new from template…" :icon :template-20 :category :workspace
      :on-invoke-event [:items.new.modal.state/go-to-template-screen {:parent-id parent-id}]}]))

(defn- spelling-commands
  "Check spelling, Spelling settings and a command to check in each language.
  Original: hEe (XDe for the languages)."
  []
  (let [on? (<sub :editor.spelling.state/check-spelling?)
        current (spelling/current-language)]
    (into [{:id :check-spelling :title "Check spelling" :icon (when on? :check-2-20) :category :spelling
            :on-invoke-event [:editor.spelling.state/set-check-spelling (not on?)]}
           {:id :spelling-settings :title "Spelling settings" :icon :obj-sliders-vert-20 :category :spelling
            :on-invoke-event [:editor.spelling.settings/open]}]
          (when on?
            (for [[code {:keys [name]}] (sort-by (comp :name val) packs/packs)]
              {:id (keyword (str "spelling-language-" code)) :title name :icon (when (= code current) :check-2-20)
               :category :spelling-language :on-invoke-event [:editor.spelling.state/set-language code]})))))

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

(defn- server-commands
  "The commands that need a server: the workspace's settings pages, Go to Teams, Create new
  workspace, Log out and Switch workspace. Original: Nre (main.js:244010-244045)."
  []
  (let [active (<sub :workspace.state.get/active-workspace)
        admin? (boolean (:admin active))
        settings (fn [id title icon tab & {:as more}]
                   (merge {:id id :title title :icon icon :category :workspace
                           :on-invoke-event [:workspace.settings.state/open-settings tab]}
                          more))]
    (into [(settings :go-to-teams "Go to Teams" :team-20 :teams)
           ;; Original: n$m (ask-boards, "Agent"). Without AI on the server it opens the panel, which says how to turn it on.
           {:id :open-ai-chat :title "Agent" :icon :ask-ai-outline-20 :category :workspace :shortcut "defmod-."
            :keywords ["ai" "ask" "ask boards"] :disabled? (not (<sub :ai.chat.state/available?))
            :on-invoke-event [:ai.chat.state/toggle-open]}
           (settings :preferences "Preferences" :obj-sliders-horz-20 :prefs)
           (settings :account-settings "Account settings" :avatar-outline-20 :account)
           (settings :custom-emojis "Custom emojis" :smiley-20 :emojis)
           (settings :workspace-settings "Workspace settings" :settings-outline-20 :general :disabled? (not admin?))
           (settings :invite-people "Invite people" :person-add-outline-20 :members :disabled? (not admin?))
           (settings :manage-people "Manage people" :team-20 :members)
           {:id :create-new-workspace :title "Create new workspace" :icon :add-20 :category :workspace
            :on-invoke-event [:workspace.settings.state/open-settings :create]}
           {:id :log-out :title "Log out" :icon :exit-right-20 :category :workspace :on-invoke-fn api/logout!}]
          (concat
           (when (<sub :app.api/billing?)
             [(settings :billing "Billing" :credit-card-20 :billing :disabled? (not admin?))])
           (for [{:keys [workspace-id name]} (<sub :workspace.state.get/workspaces)]
             {:id (keyword (str "switch-ws-" workspace-id)) :title name :category :switch-workspace
              :disabled? (= workspace-id (:workspace-id active))
              :on-invoke-fn #(server/switch-workspace! workspace-id)})))))

(defn- debug-commands
  "Open or close the debug sidebar, for staff and developers. Original: the command of Nre
  (main.js:244023)."
  []
  (let [open? (<sub :debug.sidebar.state/open?)]
    [{:id :toggle-debug-sidebar :title (if open? "Close debug sidebar" "Open debug sidebar") :icon :bug-20
      :category :debug :shortcut "defmod-shift-f12" :disabled? (not (<sub :debug.sidebar.state/debug?))
      :on-invoke-event [:debug.sidebar.state/toggle-sidebar]}]))

(defn- commands* []
  (let [current (<sub :color-mode.state/color-mode)
        options (<sub :color-mode.state/color-mode-options)]
    [registry/commands (vec (concat (butlast help-commands)
                                    ;; Original order: lre comes before the download (mre).
                                    (when (and (<sub :app.api/server-mode?) (<sub :app.api/platform?)) [report-command])
                                    [(last help-commands)]
                                    (color-mode-commands current options) (navigation-commands) (debug-commands) (new-item-commands) (spelling-commands)
                                  (when (<sub :app.api/server-mode?) (server-commands))))]))

(defn app-commands [] [commands*])
