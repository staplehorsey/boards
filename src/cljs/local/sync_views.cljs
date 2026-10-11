(ns local.sync-views
  "The local editions' server dialogs (docs/DISTRIBUTION.md):

  - **Sync with a server**: sign in to a Boards server (local.remote), pick
    the boards to sync with it, see how syncing goes, settle conflicts
    (local.sync), sign out.
  - **Server-feature prompts**: a feature that needs a server (sharing,
    inviting people, notifications, agents…) explains that, and offers to
    sign in to one or to set one up, instead of failing or hiding.

  Both render in a root of their own over the app, like the tour. Neither
  shows in parity runs (`?parity`), which compare the app with the reference
  build."
  (:require [app.api :as api]
            [app.version :as version]
            [clojure.string :as str]
            [common.button :as button]
            [common.checkbox :refer [checkbox]]
            [common.select :as select]
            [common.fancy-input :refer [fancy-input]]
            [items.state :as items]
            [items.state.ops]
            [items.state.select]
            [local.browser-boards :as browser-boards]
            [local.browser-db :as browser-db]
            [local.library :as library]
            [local.remote :as remote]
            [local.sync :as sync]
            [reagent.core :as r]
            [reagent.dom.client :as rdc]
            [uni.core :refer [css cx]]
            [uni.flow :as flow]))

(defonce ^{:doc "The open dialog: {:kind :sync} or {:kind :prompt :feature k
  :item-id id}, or nil."}
  dialog (r/atom nil))

(defn- parity-run? []
  (.has (js/URLSearchParams. js/location.search) "parity"))

(defn enabled?
  "Whether the local editions' server prompts show (not in server mode, not
  in parity runs)."
  []
  (and (not (parity-run?)) (not (api/server-mode?))))

(defn show-sync! [] (reset! dialog {:kind :sync}))
(defn close! [] (reset! dialog nil))

(def features
  "What each server feature is, for its prompt."
  {:share {:title "Share with people"
           :body "Sharing a board with people, teams or a link (with a password, or public) needs a Boards server: it keeps the board where they can open it."}
   :invite {:title "Invite people"
            :body "Inviting people to work with you, with their own accounts and roles, needs a Boards server."}
   :notifications {:title "Inbox and notifications"
                   :body "Mentions, replies, assignments and email notifications come from other people on a Boards server."}
   :comments {:title "Comments from others"
              :body "Your comments stay with your boards. To discuss a board with other people, sync it with a Boards server and share it there."}
   :templates {:title "Templates"
               :body "Saving a board as a template for your team needs a Boards server. For yourself, export the board and import a copy whenever you need one."}
   :voting {:title "Voting"
            :body "Voting sessions count other people's votes, on a Boards server."}
   :ai {:title "AI agents and MCP"
        :body "The Boards agent and AI ideas on mind maps run on a Boards server: with the server's AI key, or one you bring (its Settings → My AI). Agents such as Claude edit your boards through its MCP endpoint, with an API token from Settings → Developers."}
   :history {:title "History"
             :body "A Boards server keeps every change to a board, and its time machine steps through them."}})

(defn prompt!
  "Shows the prompt for server feature `feature` (a key of `features`),
  about item `item-id` when there is one."
  ([feature] (prompt! feature nil))
  ([feature item-id] (reset! dialog {:kind :prompt :feature feature :item-id item-id})))

;; ---------------------------------------------------------------------------
;; Pieces

(def ^:private text-muted "var(--us-fg-subtle-ec02c4a4)")
(def ^:private danger "var(--us-fg-accent-danger-b6a01cf0)")
(def ^:private success "var(--us-fg-accent-green-86c68edc)")
(def ^:private border "var(--us-border-subtle-7ef9e9b5)")

(def ^:private title-class
  "A section's title. Original: the settings rows' 15px medium titles (us-86e79ae0)."
  (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0")
      (css :color (v :fg-base) :margin-bottom "8px")))

(defn- section [title & children]
  (into [:div {:class (css :margin-top "16px")}
         (when title [:div {:class title-class} title])]
        children))

(defn- code-block [text]
  [:pre {:class (css :background-color (v :bg-subtlest) :border-radius "4px" :padding "8px 12px" :overflow-x :auto)
         :style {:margin "6px 0" :font "12px/1.5 ui-monospace,SFMono-Regular,Menlo,monospace" :white-space :pre-wrap
                 :word-break :break-all}}
   text])

(defn- link [href text]
  [:a {:href href :target "_blank" :rel "noopener noreferrer" :class (css :color (v :fg-accent-blue))} text])

(def ^:private repo "https://github.com/staplehorsey/boards")

(defn- own-server-guide []
  [:div
   [:p {:style {:margin "0 0 6px"}}
    "Your own Boards server is one container, with its database inside. On any machine with Docker:"]
   [code-block (str "git clone " repo " && cd boards\ndocker compose up -d")]
   [:p {:style {:margin "6px 0 0" :color text-muted :font-size "13px"}}
    "Then open http://localhost:8080 (or the machine's address), create the owner account, and sign in to it here. "
    [link (str repo "/blob/main/docs/EDITIONS.md") "Editions and settings"] "."]])

(defn- format-time [ms]
  (when ms (.toLocaleTimeString (js/Date. ms) js/undefined #js {:hour "2-digit" :minute "2-digit"})))

;; ---------------------------------------------------------------------------
;; Sign-in

(defn- sign-in-form [{:keys [intro]}]
  (r/with-let [address (r/atom (or (some-> @remote/connection :server) ""))
               busy? (r/atom false)
               error (r/atom nil)]
    (let [submit! (fn [^js e]
                    (some-> e .preventDefault)
                    (reset! error nil)
                    (reset! busy? true)
                    (-> (remote/sign-in! @address)
                        (.then (fn [_] (sync/forget!) (reset! dialog {:kind :sync})))
                        (.catch (fn [e] (reset! error (or (some-> (ex-data e) :body :message) (.-message e)))))
                        (.finally #(reset! busy? false))))]
      [:form {:on-submit submit!}
       (when intro [:p {:style {:margin "0 0 10px"}} intro])
       [:label {:style {:display :block :font-size "13px" :margin-bottom "4px"}} "Server address"]
       [:div {:style {:display :flex :gap "8px"}}
        ;; The original's text field ($W.jW).
        [fancy-input {:type :text :value @address :placeholder "boards.example.com" :auto-focus? true
                      :data-wc "sync-server-address" :disabled? @busy? :size :s :container-style {:flex 1 :min-width 0}
                      :on-change #(reset! address (.. % -target -value))}]
        [button/styled-button {:variant :primary :size :s :disabled? (or @busy? (str/blank? @address))
                               :on-click submit! :data-wc "sync-sign-in"}
         (if @busy? "Signing in…" "Sign in")]]
       (when-let [message @error]
         [:p {:role :alert :data-wc "sync-error" :style {:color danger :margin "8px 0 0" :font-size "13px"}} message])
       [:p {:style {:color text-muted :font-size "12px" :margin "8px 0 0"}}
        "A window opens on the server to sign in and allow this app. Your boards stay here too, and keep working offline."]])))

;; ---------------------------------------------------------------------------
;; Choosing boards

(defn- library-roots
  "The boards and folders directly in My boards (not in the trash), and the
  linked ones wherever they are."
  [db links]
  (->> (concat (vals (items/children db library/folder-id)) (keep #(items/get-item db %) (keys links)))
       (filter #(and (#{:file :folder :multipage} (:item-type %)) (not (items/deleted? %)) (not (items/removed? %))))
       (distinct)
       (sort-by #(str/lower-case (str (or (get-in % [:data :title]) (get-in % [:data :name]) ""))))))

(defn- item-title [item]
  (or (not-empty (str (or (get-in item [:data :title]) (get-in item [:data :name]))))
      (case (:item-type item) :folder "Untitled folder" :multipage "Untitled tabbed folder" "Untitled board")))

(defn- board-list []
  (let [db @flow/app-db
        links (:links @sync/sync-state)
        roots (library-roots db links)
        {:keys [running?]} @sync/status]
    [:div {:data-wc "sync-board-list"
           :style {:max-height "220px" :overflow-y :auto :border (str "1px solid " border) :border-radius "4px"}}
     (if (empty? roots)
       [:div {:style {:padding "10px" :color text-muted}} "My boards is empty."]
       (for [item roots
             :let [id (:item-id item)
                   linked? (contains? links id)]]
         ^{:key (str id)}
         [:div {:data-item-id (str id)
                :style {:display :flex :align-items :center :gap "8px" :padding "6px 10px"
                        :border-bottom (str "1px solid " border)}}
          [checkbox {:checked? linked? :disabled? running? :data-wc "sync-board-toggle" :style {:flex 1 :min-width 0}
                     :on-change (fn [] (if linked? (sync/unlink! id) (sync/link! [id])))}
           [:span {:style {:overflow :hidden :text-overflow :ellipsis :white-space :nowrap}}
            (item-title item)
            (case (:item-type item)
              :folder [:span {:style {:color text-muted}} " (folder)"]
              :multipage [:span {:style {:color text-muted}} " (tabbed folder)"]
              nil)]]
          (when linked? [:span {:style {:color success :font-size "12px"}} "Synced"])]))]))

(defn- conflicts-view []
  (when-let [conflicts (not-empty (:conflicts @sync/sync-state))]
    [section (str "Changed in both places (" (count conflicts) ")")
     [:p {:style {:margin "0 0 6px" :color text-muted :font-size "13px"}}
      "These changed here and on the server since the last sync. This computer's version was kept on both; the server's is here (and in the board's history there)."]
     [:div {:style {:max-height "140px" :overflow-y :auto}}
      (for [{:keys [item-id at title] :as c} conflicts]
        ^{:key (str item-id at)}
        [:div {:data-wc "sync-conflict" :style {:display :flex :align-items :center :gap "8px" :padding "4px 0"}}
         [:span {:style {:flex 1 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap}} title]
         [button/styled-button {:variant :secondary :size :s :on-click #(sync/use-server-version! c)} "Use the server's"]
         [button/styled-button {:variant :flat :size :s :on-click #(sync/dismiss-conflict! c)} "Keep mine"]])]]))

(defn- status-line []
  (let [{:keys [running? last-sync error offline? file-error]} @sync/status
        links (:links @sync/sync-state)]
    [:div {:data-wc "sync-status" :style {:font-size "13px" :color (if error danger text-muted) :margin-top "8px"}}
     (cond
       running? "Syncing…"
       error error
       offline? "Can't reach the server: your changes are kept here and sync when it's back."
       (empty? links) "Pick boards to sync. They stay here too, and work offline."
       (and last-sync file-error) (str "Synced at " (format-time last-sync) ", but a file didn't upload: " file-error)
       last-sync (str "Synced at " (format-time last-sync) ".")
       :else "Not synced yet.")]))

(defn- connected-view []
  (let [{:keys [server user workspaces workspace-id revoked?]} @remote/connection]
    [:div
     [:div {:style {:display :flex :align-items :baseline :gap "8px" :flex-wrap :wrap}}
      [:span "Signed in to " [link server (str/replace server #"^https?://" "")]
       (when-let [email (:email user)] [:span {:style {:color text-muted}} " as " email])]]
     (when revoked?
       [:p {:role :alert :style {:color danger :font-size "13px"}}
        "The server no longer accepts this app's sign-in (it was revoked, or the account changed). Sign out and in again."])
     (when (> (count workspaces) 1)
       [section "Workspace"
        [select/select {:value (str workspace-id) :aria {:aria-label "Workspace" :data-wc "sync-workspace"}
                        :disabled? (boolean (seq (:links @sync/sync-state)))
                        :options (for [{:keys [workspace-id name]} workspaces] {:value (str workspace-id) :label name})
                        :on-change #(do (remote/choose-workspace! (uuid %)) (sync/forget!))}]
        (when (seq (:links @sync/sync-state))
          [:div {:style {:color text-muted :font-size "12px" :margin-top "4px"}} "Stop syncing every board to change the workspace."])])
     [section "Boards to sync" [board-list] [status-line]]
     [conflicts-view]
     [:div {:style {:display :flex :gap "8px" :margin-top "16px" :justify-content :flex-end :flex-wrap :wrap}}
      [button/styled-button {:variant :flat :size :s :data-wc "sync-sign-out"
                             :on-click (fn [] (sync/forget!) (remote/sign-out!))}
       "Sign out"]
      [button/styled-button {:variant :secondary :size :s
                             :on-click #(js/window.open (str server "/") "_blank" "noopener")}
       "Open the server"]
      [button/styled-button {:variant :primary :size :s :data-wc "sync-now" :disabled? (:running? @sync/status)
                             :on-click sync/sync-now!}
       "Sync now"]]]))

(def ^:private heading-class
  "A dialog's title. Original: the settings' section heading $W.o8 (18px bold)."
  (cx "us-b11a0c3a us-68b53c54" (css :margin-bottom "12px" :padding-right "32px")))

(defn- sync-dialog []
  [:<>
   [:h2 {:class heading-class} "Sync with a Boards server"]
   (if (remote/connected?)
     [connected-view]
     [:<>
      [sign-in-form {:intro "Sign in to a Boards server (your own, your team's or a hosted one) to keep chosen boards in sync with it and share them there."}]
      [section "No server yet?" [own-server-guide]]])])

;; ---------------------------------------------------------------------------
;; Prompts

(defn- prompt-dialog [{:keys [feature item-id]}]
  (let [{:keys [title body]} (get features feature {:title "This needs a server" :body ""})
        connected? (remote/connected?)
        item (some->> item-id (items/get-item @flow/app-db))
        synced? (and item-id (sync/linked? item-id))
        server (:server @remote/connection)]
    [:<>
     [:h2 {:class heading-class} title]
     [:p {:style {:margin "0 0 6px"}} body]
     (cond
       (and connected? synced?)
       [:<>
        [:p {:style {:margin "8px 0"}} (str "\"" (item-title item) "\" syncs with " server ". Do this there:")]
        [:div {:style {:display :flex :justify-content :flex-end :gap "8px" :margin-top "12px"}}
         [button/styled-button {:variant :primary :size :s
                                :on-click #(js/window.open (str server "/?item=" item-id) "_blank" "noopener")}
          "Open it on the server"]]]

       (and connected? item (#{:file :folder :multipage} (:item-type item)))
       [:<>
        [:p {:style {:margin "8px 0"}} (str "You're signed in to " server ". Sync this " (case (:item-type item) :folder "folder" :multipage "tabbed folder" "board")
                                            " with it, then do this there.")]
        [:div {:style {:display :flex :justify-content :flex-end :gap "8px" :margin-top "12px"}}
         [button/styled-button {:variant :primary :size :s :data-wc "prompt-sync-item"
                                :on-click (fn [] (sync/link! [item-id]) (show-sync!))}
          "Sync it"]]]

       connected?
       [:div {:style {:display :flex :justify-content :flex-end :gap "8px" :margin-top "12px"}}
        [button/styled-button {:variant :primary :size :s
                               :on-click #(js/window.open (str server "/") "_blank" "noopener")}
         "Open the server"]]

       ;; The browser library on a server's address (local.browser-boards): that server's account.
       @browser-boards/home
       [:<>
        [:p {:style {:margin "8px 0"}}
         (str (if (browser-boards/sign-up?) "Sign up or log in" "Log in") " to do this. The boards you made here come with you.")]
        [:div {:style {:display :flex :justify-content :flex-end :gap "8px" :margin-top "12px"}}
         (when (browser-boards/sign-up?)
           [button/styled-button {:variant :secondary :size :s :on-click browser-boards/log-in!} "Sign up"])
         [button/styled-button {:variant :primary :size :s :data-wc "prompt-log-in" :on-click browser-boards/log-in!} "Log in"]]]

       :else
       [:<>
        [section "Sign in to a server" [sign-in-form {}]]
        [section "Or set up your own" [own-server-guide]]])]))

;; ---------------------------------------------------------------------------
;; The overlay

(defn- overlay []
  (when-let [{:keys [kind] :as d} @dialog]
    [:div {:style {:position :fixed :inset 0 :z-index 10001 :display :flex :align-items :center :justify-content :center
                   :background "rgba(10,14,18,.45)"}
           :on-pointer-down (fn [^js e] (when (identical? (.-target e) (.-currentTarget e)) (close!)))}
     ;; The modal card (YAj): its background, radius and shadow, the 14px body type, FT to close.
     [:div {:role :dialog :aria-modal true :data-wc (str "server-" (name kind) "-dialog")
            :aria-label (if (= :sync kind) "Sync with a server" "Needs a server")
            :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1.4 "us-f3b60761")
                       (css :position :relative :overflow-y :auto :padding "24px" :border-radius "10px"
                            :background-color (v :bg-modal) :color (v :fg-base) :box-shadow (v :shadow-strongest-elevated)))
            :style {:width "460px" :max-width "calc(100vw - 32px)" :max-height "calc(100vh - 48px)" :box-sizing :border-box}}
      [button/styled-button {:aria {:label "Close"} :on-click close! :size :tiny :variant :borderless
                             :class (cx (css :height "32px" :padding 0 :position :absolute :right "8px" :top "8px" :width "32px" :z-index 1)
                                        (css :color (v :fg-subtler))
                                        [(css "&:not(:disabled):hover" {:color (v :fg-base)})])}
       [button/button-icon :close-16]]
      (case kind
        :sync [sync-dialog]
        :prompt [prompt-dialog d]
        nil)
      [:div {:class (css :color (v :fg-subtler) :margin-top "16px" :text-align :right) :style {:font-size "11px"}}
       (str "Boards " version/version)]]]))

(defn- on-key [^js e]
  (when (and @dialog (= "Escape" (.-key e)))
    (close!)))

(defn- install-test-hooks!
  "window.__boardsLocalSync, for tests/editions/local-sync.mjs."
  []
  (set! js/window.__boardsLocalSync
        #js {:status (fn [] (clj->js @sync/status))
             :connected (fn [] (remote/connected?))
             :links (fn [] (clj->js (map str (keys (:links @sync/sync-state)))))
             :conflicts (fn [] (count (:conflicts @sync/sync-state)))
             :syncNow (fn [] (sync/sync-now!))
             :live (fn [] (sync/live-connected?))
             :selectedId (fn [] (str (:items.state.select/selected-item-id @flow/app-db)))
             :parentId (fn [id] (some-> (items/get-item @flow/app-db (uuid id)) :parent-id str))
             :children (fn [id] (clj->js (for [item (vals (items/children @flow/app-db (uuid id)))
                                               :when (not (items/deleted? item))]
                                           {:id (str (:item-id item)) :type (name (:item-type item))
                                            :text (str (get-in item [:data :text]))
                                            :title (get-in item [:data :title])})))
             ;; An object with `data` (JSON) on board `board-id`, as the library adds one.
             :addObject (fn [board-id data]
                          (let [id (random-uuid)]
                            (flow/dispatch-sync ::test-add-object
                                                {:item-id id :parent-id (uuid board-id) :item-type :object
                                                 :data (js->clj data :keywordize-keys true)})
                            (str id)))
             :putFile (fn [id text type] (browser-db/put-value "assets" id (js/Blob. #js [text] #js {:type type})))
             :readFile (fn [id] (-> (browser-db/get-value "assets" id) (.then #(some-> ^js % .text))))
             :rename (fn [id title]
                       (flow/dispatch-sync :items.state.ops/update-item (uuid id) #(assoc-in % [:data :title] title)))}))

(flow/reg-event ::test-add-object (fn [db item] (items/upsert-item db item)))

(defonce ^:private root (atom nil))

(defn install!
  "Mounts the dialogs and starts syncing (local.sync) in the local editions."
  []
  (when (and (enabled?) (not @root))
    (let [el (js/document.createElement "div")]
      (set! (.-id el) "boards-server-dialogs")
      (.append js/document.body el)
      (reset! root (rdc/create-root el))
      (rdc/render @root [overlay])
      (.addEventListener js/document "keydown" on-key true))
    (install-test-hooks!)
    (sync/install!)))

;; Used by the menus of other namespaces through these events, so they need
;; not require this one.
(flow/reg-event ::show-sync (fn [db] (show-sync!) db))
(flow/reg-event ::prompt (fn [db feature & [item-id]] (prompt! feature item-id) db))
