(ns navbar.views
  "The sidebar (navbar): its toggle button, header (sidebar icon, create
  button), the item tree, Trash, and the resize handle.
  Original: nyh, KZe, OZe, uZe, UPe, wPe, zKe, $Ye, UYe, KXe, GXe, BXe, eEe, gQe
  (main.js:244588-249110)."
  (:require [command.registry]
            [account.state.user]
            [app.context-menu.views]
            [app.api]
            [app.root.state]
            [common.elevated :refer [elevated] :as elevated]
            [common.hover :refer [hoverable]]
            [common.icon :refer [icon]]
            [common.resize :as resize]
            [common.tooltip :refer [tooltip]]
            [items.model]
            [items.new.modal.state]
            [items.new.modal.views]
            [items.new.state]
            [items.state]
            [items.dnd.navitem.state]
            [items.state.access]
            [items.state.ops]
            [items.state.pinlist :as pinlist]
            [items.trash.state]
            [items.url]
            [navbar.state :as navbar]
            [notifications.state]
            [items.share.navbar]
            [local.browser-boards :as browser-boards]
            [local.sync-views :as sync-views]
            [navbar.views.items :as items]
            [navbar.views.workspace :as workspace-views]
            [red.content-size]
            [red.dom :as dom]
            [red.platform :as platform]
            [team.state.workspace-teams]
            [team.views.icon]
            [theme.editor.state]
            [workspace.settings.state]
            [workspace.views.viewer-upgrade :as viewer-upgrade]
            [red.react :as react]
            [red.router :as router]
            [reagent.core :as r]
            [red.keyboard.views :as kb]
            [red.pointer]
            [uni.core :refer [css cx]]
            [uni.flow :as flow]
            [workspace.state.get]
            [workspace.state.section]))

(def navbar-dom-id (str (gensym "navbar")))

;; ---------------------------------------------------------------------------
;; Toggle button

(defn- toggle-button []
  (let [pressed (react/use-ref false)
        [recently-toggled? set-recently-toggled!] (react/use-state false)
        visible? (flow/<sub ::navbar/navbar-visible?)
        pinned-visible? (flow/<sub ::navbar/pinned-navbar-visible?)
        tip (cond pinned-visible? "Close sidebar" visible? "Lock sidebar open")]
    ;; Suppress the focus ring briefly after the sidebar toggles.
    (react/use-effect (fn []
                        (set-recently-toggled! true)
                        (let [t (js/setTimeout #(set-recently-toggled! false) 200)]
                          #(js/clearTimeout t)))
                      #js [visible?])
    [tooltip {:alignment :bottom :tooltip tip :shortcut (when tip "defmod-e") :distance 12}
     [:div {:class (css :display :flex :position :absolute :top "8px" :left "12px" :z-index 996)}
      [hoverable {:hover- navbar/navbar-toggle-hover}
       [:button {:class (cx (css :user-select :none :display :flex :width "32px" :height "32px" :border-radius "4px" :cursor :pointer
                                 "us-a5cd1dfa us-1dfa5a25")
                            (if recently-toggled?
                              (css :outline-style :none)
                              (css "&:focus-visible" {:outline-width "4px" :outline-style :solid
                                                      :outline-color "var(--fancy-focus-ring-color,var(--border-focus))"
                                                      :outline-offset "var(--fancy-focus-ring-offset,-.5px)"}
                                   "@media (resolution<2x) &:focus-visible" {:outline-offset "var(--fancy-focus-ring-offset,-1px)"}
                                   "us-67864eea")))
                 :aria-label (when (nil? (flow/<sub :app.root.state/modal-view-id))
                               (if visible? "Close sidebar" "Open sidebar"))
                 :on-mouse-down #(.preventDefault %)
                 :on-mouse-up (fn [] (set! (.-current pressed) true)
                                (js/setTimeout #(set! (.-current pressed) false) 100))
                 :on-click (fn []
                             (common.tooltip/hide!)
                             (if (and (.-current pressed) (not visible?))
                               (flow/dispatch ::navbar/show-navbar)
                               (flow/dispatch ::navbar/toggle-pinned)))}]]]]))

(defn- mobile-toggle-button []
  (let [visible? (flow/<sub ::navbar/navbar-visible?)]
    [:div {:class (css :display :flex :position :absolute :top "8px" :left "12px" :z-index 996)}
     [:button {:class (css :user-select :none :display :flex :width "32px" :height "32px")
               :aria-label (if visible? "Close sidebar" "Open sidebar")
               :on-click #(flow/dispatch (if visible? ::navbar/hide-navbar ::navbar/show-navbar))}]]))

;; ---------------------------------------------------------------------------
;; Header

(defn sidebar-icon
  "The sidebar open/closed icon under the toggle button (original wPe)."
  [{:keys [class style]}]
  (let [elevated? (elevated/elevated?)]
    [:div {:class (cx (css :display :flex :align-items :center :justify-content :center :flex-shrink 0 :border-radius "4px"
                           :width "32px" :height "32px")
                      (if elevated? (css :color (v :fg-base-elevated)) (css :color (v :fg-base)))
                      (when (flow/<sub ::navbar/navbar-toggle-hover?)
                        (if elevated? (css :background-color (v :bg-navbar-hover)) (css :background-color (v :bg-button-secondary-hover))))
                      class)
           :style style}
     [icon {:icon (if (flow/<sub ::navbar/pinned-navbar-visible?) :sidebar-open-20 :sidebar-closed-20)}]]))

(defn- create-button
  "The round + button that opens the create-new modal (original zKe)."
  []
  (r/with-let [hover (r/atom false)]
    (let [editor? (flow/<sub :workspace.state.get/editor?)
          viewer? (flow/<sub :workspace.state.get/viewer?)
          can-request? (flow/<sub :workspace.state.get/can-request-editor-access?)
          modal-open? (flow/<sub :items.new.modal.state/modal-open?)]
      (when (or editor? (and viewer? can-request?))
        [:<>
         ;; A viewer's button is disabled and shows Mse (the viewer upgrade menu) on hover, which asks the
         ;; workspace's admins for editor access (workspace.request-role-change). The create-new commands
         ;; (qKe) are app.commands.
         [(if editor? :div viewer-upgrade/hover-card) {:class (css :position :relative :flex-shrink 0 :margin-left "8px" :z-index 1)}
          [tooltip (when (and editor? (not modal-open?))
                     {:tooltip "Create new…" :shortcut "alt-defmod-n" :alignment :bottom :distance 12 :delay :long})
           [hoverable {:hover- hover}
            [(if platform/desktop-app? :button :a)
             {:tab-index (when-not editor? -1)
              :disabled (and (not editor?) (not can-request?))
              :on-click (fn [e]
                          (when-not (or (.-metaKey e) (.-ctrlKey e))
                            (.preventDefault e)
                            (when editor? (flow/dispatch :items.new.state/show-new-item-modal {:context :create-new-button}))))
              :data-wc "create-new"
              :class (cx (css "&:focus-visible:not([disabled])" {:outline-width "4px" :outline-style :solid
                                                                 :outline-color "var(--fancy-focus-ring-color,var(--border-focus))"
                                                                 :outline-offset "var(--fancy-focus-ring-offset,-.5px)"}
                              "@media (resolution<2x) &:focus-visible:not([disabled])" {:outline-offset "var(--fancy-focus-ring-offset,-1px)"}
                              "us-081963ef")
                         (css :width "32px" :height "32px" :display :flex :align-items :center :justify-content :center
                              :border-radius "16px" :background-color (v :bg-create-new-neutral) :box-shadow (v :shadow-create-new)
                              :color (v :fg-base-elevated) "us-a5cd1dfa us-1dfa5a25")
                         [(css "&[aria-disabled=true]" {:opacity ".6"})]
                         [(css "&:hover:not([aria-disabled=true])" {:background-color (v :bg-create-new-neutral-hover)})]
                         [(css "&:disabled" {:pointer-events :none})])
              :aria-disabled (when-not editor? "true")
              :aria-label "Create new..."
              :href (when-not platform/desktop-app? (router/path [:items.routes/->new-item]))}
             [:div {:class (css :display :flex :justify-content :center :align-items :center)}
              [icon {:icon :add-16}]]]]]]]))))

(defn- header []
  [:div {:class (css :display :flex :justify-content :flex-start :align-items :center :flex-shrink 0 :height "48px" :margin-inline "12px")}
   (when-not platform/desktop-app? [:f> sidebar-icon {:class (css :margin-right "2px")}])
   ;; The workspace/account switcher (Gze), with a server; the local library
   ;; has one workspace and hides it.
   (when (app.api/server-mode?) [workspace-views/workspace-button])
   ;; Hue (the search button) shows only when logged in (Ev: :logged-in?), never locally; search
   ;; opens from the titlebar's search button.
   (when-not platform/mobile? [create-button])])

;; ---------------------------------------------------------------------------
;; Tree

(defn- my-boards-section
  "The private section header, labelled My boards locally (original GXe as
  patched by the local host adapter)."
  [{:keys [section-id scrollbar-visible?]}]
  (let [editor? (and (flow/<sub :workspace.state.get/editor?) (flow/<sub :items.state.access/can-write-content? section-id))
        route (flow/<sub :items.url/best-route section-id)
        item (flow/<sub :items.state/item section-id)]
    [items/dnd-item {:context :navbar :could-accept-drop? editor? :draggable? false :item item
                     :class (css :padding-block 0) :track-hover? true}
     [items/section-header {:section-id section-id :scrollbar-visible? scrollbar-visible? :editor? editor?
                            :on-context-menu #(app.context-menu.views/show! % [:navbar :section] {:item-id section-id})
                            :route route
                            :title (if (app.api/server-mode?) "Private" "My boards")
                            :action [items/create-child-button
                                     {:data-wc "create-new-child"
                                      :tooltip (str "Create new in " (items.model/item-label item) " …")
                                      :scrollbar-visible? scrollbar-visible?
                                      :on-click #(flow/dispatch :items.new.state/show-new-item-modal {:context :navbar-section-title :location item})}]
                            :top-level? true :expandable? true
                            :tooltip (if (app.api/server-mode?) "Only you see what is in Private" "Boards and folders saved in this browser")}]]))

(defn- section-children
  "Original: BXe. The section's team home item is left out of the rows."
  [section-id props]
  ;; JY (section home item): a private section has no team, so the lookup only (re)loads the
  ;; teams, as in the original.
  (let [home-item-id (:home-item-id (flow/<sub :team.state.workspace-teams/team section-id))]
    [items/child-rows section-id {:hidden-child-ids (if home-item-id #{home-item-id} #{})
                                  :policy {:owner {:user-id (flow/<sub :account.state.user/user-id)}}
                                  :scrollbar-visible? (:scrollbar-visible? props)}]))

(defn- section [{:keys [workspace style] :as props}]
  (let [section-id (:private-section-id workspace)
        expanded? (flow/<sub :workspace.state.section/section-expanded? section-id)]
    [:div {:class (css :display :flex :flex-direction :column :gap "2px") :style style
                :data-wc (when (app.api/server-mode?) "private-section")}
     [my-boards-section (assoc props :section-id section-id)]
     (when expanded?
       [section-children section-id props])]))

(defn- shared-section
  "The workspace's shared section: every member sees what is in it. The
  original shows it as the everyone team, named after the workspace."
  [{:keys [workspace scrollbar-visible?] :as props}]
  (let [section-id (:shared-section-id workspace)
        item (flow/<sub :items.state/item section-id)
        editor? (and (flow/<sub :workspace.state.get/editor?) (flow/<sub :items.state.access/can-write-content? section-id))
        route (flow/<sub :items.url/best-route section-id)
        expanded? (flow/<sub :workspace.state.section/section-expanded? section-id)]
    (when item
      [:div {:class (css :display :flex :flex-direction :column :gap "2px") :data-wc "shared-section"}
       [items/dnd-item {:context :navbar :could-accept-drop? editor? :draggable? false :item item
                        :class (css :padding-block 0) :track-hover? true}
        [items/section-header {:section-id section-id :scrollbar-visible? scrollbar-visible? :editor? editor?
                               :on-context-menu #(app.context-menu.views/show! % [:navbar :section] {:item-id section-id})
                               :route route
                               :title (:name workspace)
                               :action [items/create-child-button
                                        {:data-wc "create-new-child"
                                         :tooltip (str "Create new in " (:name workspace) " …")
                                         :scrollbar-visible? scrollbar-visible?
                                         :on-click #(flow/dispatch :items.new.state/show-new-item-modal {:context :navbar-section-title :location item})}]
                               :top-level? true :expandable? true
                               :tooltip (str "Everyone in " (:name workspace) " sees what is here")}]]
       (when expanded?
         [section-children section-id props])])))

(defn- team-section
  "A team's section: its icon and name, with the section's items under it.
  Original: KXe (GXe for the header with the team's icon, BXe for the rows)."
  [{:keys [team scrollbar-visible?] :as props}]
  (let [section-id (:section-id team)
        item (flow/<sub :items.state/item section-id)
        editor? (and (flow/<sub :workspace.state.get/editor?) (flow/<sub :items.state.access/can-write-content? section-id))
        route (flow/<sub :items.url/best-route section-id)
        expanded? (flow/<sub :workspace.state.section/section-expanded? section-id)]
    (when item
      [:div {:class (css :display :flex :flex-direction :column :gap "2px") :data-wc "team-section"}
       [items/dnd-item {:context :navbar :could-accept-drop? editor? :draggable? false :item item
                        :class (css :padding-block 0) :track-hover? true}
        [items/section-header {:section-id section-id :scrollbar-visible? scrollbar-visible? :editor? editor?
                               :on-context-menu #(app.context-menu.views/show! % [:navbar :section] {:item-id section-id})
                               :route route
                               :title (:name team)
                               :icon [team.views.icon/glyph {:team team}]
                               :action [items/create-child-button
                                        {:data-wc "create-new-child"
                                         :tooltip (str "Create new in " (:name team) " …")
                                         :scrollbar-visible? scrollbar-visible?
                                         :on-click #(flow/dispatch :items.new.state/show-new-item-modal {:context :navbar-section-title :location item})}]
                               :top-level? true :expandable? true
                               :tooltip (if (:private? team) "Private team: only its members see these items" "Open team")}]]
       (when expanded?
         [items/child-rows section-id {:policy {:owner {:user-id (flow/<sub :account.state.user/user-id)}}
                                       :scrollbar-visible? (:scrollbar-visible? props)}])])))

(defn- teams-section
  "The teams the user can open, each with its section; shown once there are
  some (a workspace without teams has none). \"Create team…\" opens the
  workspace settings' teams. Original: tYe (the Teams header and its create
  button) with KXe per team."
  [props]
  (let [teams (flow/<sub :team.state.workspace-teams/tree-teams)]
    (when (seq teams)
      [:div {:class (css :display :flex :flex-direction :column :gap "2px") :data-wc "teams-section"}
       [items/section-header {:section-key :team-sections :top-level? true :expandable? true :title "Teams"
                              :editor? true :tooltip "Teams in this workspace"
                              :action [items/create-child-button
                                       {:data-wc "create-team" :tooltip "Create team…"
                                        :scrollbar-visible? (:scrollbar-visible? props)
                                        :on-click #(flow/dispatch :workspace.settings.state/open-settings :teams)}]}]
       (when (flow/<sub :workspace.state.section/section-expanded? :team-sections)
         (for [team teams]
           ^{:key (str (:team-id team))} [team-section (assoc props :team team)]))])))

(defn- favorites-section
  "The user's favorites: a header and a row per item, shown once there are
  some. Original: PUe (the favorites pinlist's header and the rows NUe)."
  []
  (when (flow/<sub :items.state.pinlist/available?)
    (let [favorites (flow/<sub :items.state.pinlist/items)]
      (when (seq favorites)
        [:div {:class (css :display :flex :flex-direction :column :gap "2px") :data-wc "favorites-section"}
         [items/section-header {:section-key :favorites :top-level? true :expandable? true
                                :title pinlist/title :tooltip "Your favorite boards and folders"}]
         (when (flow/<sub :workspace.state.section/section-expanded? :favorites)
           (for [item favorites]
             ^{:key (:item-id item)} [items/item-row {:item item :in-favorites? true}]))]))))

(defn- trash-drop-indicator
  "The red box around Trash while items can be dropped on it. Original: dEe."
  [item-id]
  (when (flow/<sub :items.dnd.navitem.state/target-parent-item-id? item-id)
    [:div {:class (cx (css :position :absolute :top "1px" :left 0 :bottom "1px" :width "100%" :z-index 1 :border-radius "4px"
                           :pointer-events :none)
                      (css :border-color (v :fg-accent-red) :border-width "2px" :border-style :solid))}]))

(defn- trash-row []
  (when-let [trash (flow/<sub :items.trash.state/trash)]
    [items/link-row {:folder trash :title "Trash" :icon :delete-outline-20 :editor? true
                     ;; Dropping items on Trash deletes them. Original: bEe, aEe, dEe.
                     :on-drop (fn [{:keys [dragged-item-ids]}]
                                (doseq [id dragged-item-ids]
                                  (flow/dispatch :items.state.ops/remove-item (flow/sub @flow/app-db :items.state/item id))))
                     :can-accept-drop-f (fn [{:keys [dragged-item-ids pos db]}]
                                          (and (= :into pos)
                                               (every? #(flow/sub db :items.state.access/can-delete? %) dragged-item-ids)))
                     :highlight* trash-drop-indicator}]))

(defn- inbox-badge
  "The number of unread notifications. Original: PYe."
  [n]
  [:div {:data-wc "inbox-badge"
         :style {:display "flex" :align-items "center" :justify-content "center" :min-width 18 :height 18
                 :padding "0 5px" :margin-left 8 :border-radius 9 :font-size 11 :font-weight 600
                 :color "#FFFFFF" :background-color "oklch(51% 0.255129 301)"}}
   (if (> n 50) "50+" n)])

(defn- inbox-row
  "The Inbox row with its unread count (server mode: the local app tells no
  one anything). Original: SYe."
  []
  (let [unread (flow/<sub :notifications.state/unread-count)]
    [items/link-row {:title [:div {:style {:display "flex" :align-items "center"}} "Inbox"
                             (when (pos? unread) [inbox-badge unread])]
                     :icon :inbox-20
                     :route [:notifications.routes/->inbox {}]
                     :selected? (flow/<sub :notifications.state/active?)}]))

(defn- tree-content [workspace]
  [:<>
   ;; Inbox, recents and shared-with-me are hosted features, empty locally.
   [:div {:class (css :display :flex :flex-direction :column :gap "2px")}
    (when (and (app.api/server-mode?) (not (:guest workspace))) [inbox-row])
    ;; The local editions (not in parity runs): the Inbox says it needs a server (local.sync-views).
    (when (sync-views/enabled?)
      [items/link-row {:title "Inbox" :icon :inbox-20 :selected? false :href "#inbox"
                       :on-click (fn [^js e] (.preventDefault e) (sync-views/prompt! :notifications))}])
    (when (app.api/server-mode?)
      [items.share.navbar/shared-with-me :except (:shared-item-id workspace)])]
   ;; PUe (the favorites pinlist) needs :logged-in? (Ev): a server's users have it.
   (when-not (:guest workspace) [favorites-section])
   (when-not (:guest workspace) [section {:workspace workspace}])
   ;; The local edition on a server's address, for someone without an account (local.browser-boards).
   [browser-boards/local-card]
   (when (and (not (:guest workspace)) (:shared-section-id workspace)) [shared-section {:workspace workspace}])
   (when-not (:guest workspace) [teams-section {}])
   ;; A guest's tree is what is shared with them: the shared board or folder.
   (when (:guest workspace)
     [:div {:class (css :display :flex :flex-direction :column :gap "2px" :flex 1)}
      (when-let [root (flow/<sub :items.state/item (:shared-item-id workspace))]
        [items/item-row {:item root :scrollbar-visible? false}])
      ;; Without an account: boards of their own, in this browser (local.browser-boards).
      (when (:visitor? (flow/<sub :account.state.user/user))
        [browser-boards/guest-card workspace])])
   [:div {:class (css :display :flex :flex-direction :column :gap "2px")}
    ;; FSe: the "Templates & color themes" library folder, once a custom theme has made it.
    ;; Saved templates are also an ordinary Templates folder (template.state) in the tree.
    (when-let [library (flow/<sub :theme.editor.state/library-folder)]
      [items/link-row {:folder library :title "Templates & color themes" :icon :template-20}])
    [trash-row]]])

(defonce ^:private scroll-positions (atom {}))

(defn- scroll-shadow
  "Fading edge shown when the tree scrolls past the top or bottom (original TYe)."
  [{:keys [top? show? style]}]
  [:div {:class (cx (css :position :absolute :pointer-events :none :left 0 :right 0 :height "16px"
                         :transition-property :opacity :transition-duration ".15s" :transition-timing-function "cubic-bezier(.4,0,.2,1)"
                         "us-c72b2fa2 us-87fd4856 us-220a9ef5")
                    (css :transition-duration ".2s")
                    (if top?
                      (css :top 0 :background-image "linear-gradient(to bottom, var(--bg-navbar) 0, transparent 100%)")
                      (css :bottom 0 :background-image "linear-gradient(to top, var(--bg-navbar) 0, transparent 100%)"))
                    (when-not show? (css :opacity 0)))
         :style style}])

(defn- tree [workspace]
  (r/with-let [at-top? (r/atom true)
               at-bottom? (r/atom true)]
    (let [section-id (:private-section-id workspace)
          ;; Reading the teams loads them (the tree shows a section for each), as in the original.
          _teams (flow/<sub :team.state.workspace-teams/active-workspace-teams)
          track! (fn [^js el]
                   (swap! scroll-positions assoc section-id (.-scrollTop el))
                   (reset! at-bottom? (>= (+ (.-scrollTop el) (.-clientHeight el)) (.-scrollHeight el)))
                   (reset! at-top? (<= (.-scrollTop el) 0)))]
      [:div {:class (cx (css :display :flex :flex-direction :column :flex-grow 1 :flex-shrink 1 :flex-basis 0)
                        (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 500 :line-height 1 "us-9b995e01"))}
       [:div {:class (css :display :flex :flex-direction :column :flex-grow 1 :flex-shrink 1 :flex-basis 0 :position :relative)}
        [resize/observer {:on-resize (fn [entries] (some-> (first entries) .-target track!))}
         [:div {:class (cx (css :flex-grow 1 :flex-shrink 1 :flex-basis 0 :min-height 0 :height "1px" :overflow-y :auto :overflow-x :hidden
                                :display :flex :flex-direction :column :padding "12px" :gap "8px" :touch-action :pan-x :touch-action :pan-y
                                :--us-scrollbar-thumb (v :bg-strong-elevated) :scrollbar-color "var(--us-scrollbar-thumb) var(--us-scrollbar-track)"
                                :--us-scrollbar-track :transparent :scrollbar-color "var(--us-scrollbar-thumb) var(--us-scrollbar-track)"
                                :scrollbar-width :thin "us-3fb229c7")
                           [(css "@supports selector(::-webkit-scrollbar) &::-webkit-scrollbar" {:background-color "#0000"})
                            (css "@supports selector(::-webkit-scrollbar) &::-webkit-scrollbar" {:width "6px"})
                            (css "@supports selector(::-webkit-scrollbar) &::-webkit-scrollbar-track" {:background-color "#0000"})
                            (css "@supports selector(::-webkit-scrollbar) &::-webkit-scrollbar-thumb" {:background-color (v :bg-strong-elevated)})
                            (css "@supports selector(::-webkit-scrollbar) &::-webkit-scrollbar-thumb" {:background-clip :border-box})
                            (css "@supports selector(::-webkit-scrollbar) &::-webkit-scrollbar-thumb" {:border-style :none})
                            (css "@supports selector(::-webkit-scrollbar) &::-webkit-scrollbar-thumb" {:border-radius "3px"})])
                :ref (fn [el] (when el (set! (.-scrollTop el) (get @scroll-positions section-id 0)) (track! el)))
                :on-scroll #(track! (.-target %))}
          [tree-content workspace]]]
        [scroll-shadow {:top? true :show? (not @at-top?)}]
        [scroll-shadow {:top? false :show? (not @at-bottom?)}]]
       ;; Promotional notices (QVe) are hidden locally.
       ])))

;; ---------------------------------------------------------------------------
;; Resize handle

(defn- start-resize! [^js e]
  (let [start-width (flow/<sub ::navbar/navbar-width)
        start-x (:x (dom/event-pos e))
        on-move (fn [^js move]
                  (let [width (+ start-width (- (:x (dom/event-pos move)) start-x))]
                    (flow/dispatch-sync ::navbar/set-navbar-width (max 200 width) :quiet)
                    (when-not (flow/sub @flow/app-db ::navbar/did-resize?)
                      (flow/dispatch ::navbar/set-did-resize true :quiet))))
        on-up (fn on-up []
                (.removeEventListener js/window "mousemove" on-move)
                (.removeEventListener js/window "mouseup" on-up)
                (flow/dispatch ::navbar/set-resizing false))]
    (.addEventListener js/window "mousemove" on-move)
    (.addEventListener js/window "mouseup" on-up)
    (flow/dispatch ::navbar/set-resizing true)
    (flow/dispatch ::navbar/set-did-resize false)
    (.preventDefault e)))

(defn- resize-handle [{:keys [right]}]
  [:div {:class (css :position :absolute :top 0 :width "5px" :height "100%" :cursor :ew-resize :z-index 1)
         :style {:right right}
         :on-mouse-down start-resize!
         :on-double-click #(flow/dispatch ::navbar/reset-navbar-width)}])

;; ---------------------------------------------------------------------------
;; Navbar

(defn- navbar-body []
  (let [workspace (flow/<sub :workspace.state.get/active-workspace)]
    [:div {:class (cx (css :display :flex :flex-direction :column :flex 1) (when (flow/<sub ::navbar/resizing?) (css :pointer-events :none)))}
     (when workspace [tree workspace])]))

(defn- inside-navbar? [{:keys [x y]}]
  (when-let [el (js/document.getElementById navbar-dom-id)]
    (let [r (.getBoundingClientRect el)]
      (and x (<= (.-left r) x (.-right r)) (<= (.-top r) y (.-bottom r))))))

(defn- unpinned-hover*
  "Shows an unpinned navbar while the pointer is over it or its toggle, and
  hides it shortly after the pointer leaves. Original: mZe."
  [{:keys [navbar-hover-]}]
  (let [visible? (flow/<sub ::navbar/navbar-visible?)
        recently-hidden (react/use-ref false)
        modal? (some? (flow/<sub :app.root.state/current-modal))
        popup? (flow/<sub ::navbar/any-navbar-popup-visible?)
        renaming? (flow/<sub ::navbar/renaming-in-navbar?)
        pointer-in-window? (flow/<sub :red.pointer/pointer-in-window?)
        popup-was (react/use-ref popup?)
        popup-closed? (and (.-current popup-was) (not popup?))
        _ (set! (.-current popup-was) popup?)
        _ (when (and popup-closed? (inside-navbar? @red.pointer/pointer-pos)) (reset! navbar-hover- true))
        hover? @navbar-hover-
        hide-timer (react/use-ref nil)
        recent-timer (react/use-ref nil)
        clear-hide! (fn [] (js/clearTimeout (.-current hide-timer)) (set! (.-current hide-timer) nil))
        mark-hidden! (fn []
                       (some-> (.-current recent-timer) js/clearTimeout)
                       (set! (.-current recently-hidden) true)
                       (set! (.-current recent-timer)
                             (js/setTimeout (fn [] (set! (.-current recently-hidden) false)
                                              (set! (.-current recent-timer) nil))
                                            350)))
        show? (and (or (flow/<sub ::navbar/navbar-toggle-hover?)
                       popup?
                       renaming?
                       (and (flow/<sub ::navbar/desktop-toggle-hover?) (not modal?))
                       (and hover? (not (.-current recently-hidden)))
                       (flow/<sub ::navbar/resizing?))
                   (not (flow/<sub ::navbar/recently-unpinned? (js/Date.))))
        hide-now? (or (and visible? (not show?) (when-not platform/touch? (and pointer-in-window? (not hover?)))) modal?)
        hide-later? (and visible? (not show?) (not platform/touch?) (not pointer-in-window?))]
    (react/use-effect
     (fn []
       (cond
         (and (not visible?) show?) (do (flow/dispatch ::navbar/show-navbar) (clear-hide!))
         (and show? (.-current hide-timer)) (clear-hide!)
         (and visible? hide-now?) (do (mark-hidden!) (flow/dispatch ::navbar/hide-navbar) (clear-hide!))
         (and visible? hide-later? (not (.-current hide-timer)))
         (set! (.-current hide-timer)
               (js/setTimeout (fn [] (mark-hidden!) (flow/dispatch ::navbar/hide-navbar) (clear-hide!)) 350)))
       js/undefined)
     #js [visible? show? hide-now? hide-later?])
    (react/use-effect
     (fn []
       (fn []
         (when (and @(flow/subscribe ::navbar/navbar-visible?) (not @(flow/subscribe ::navbar/pin-navbar?)))
           (flow/dispatch ::navbar/hide-navbar)
           (clear-hide!))))
     #js [])
    nil))

(defn- unpinned-hover [props] [:f> unpinned-hover* props])

(defn- navbar [{:keys [class style]}]
  (r/with-let [hover (r/atom false)]
    (let [visible? (flow/<sub ::navbar/navbar-visible?)
          pinned? (flow/<sub ::navbar/pin-navbar?)
          mini? (flow/<sub :red.content-size/mini?)
          gutter (if (and visible? (not pinned?) (not mini?)) 8 0)
          width (+ (flow/<sub ::navbar/navbar-width) gutter)
          animate? (flow/<sub ::navbar/animate-navbar?)]
      [hoverable {:hover- hover}
       [:div {:class (cx (css :user-select :none :position :absolute :top 0 :bottom 0 :display :flex :flex-direction :column
                              :align-items :stretch :z-index 995 :overflow :visible)
                         (when mini? (css :width "100%"))
                         (when (pos? gutter) (css :padding-right "8px"))
                         (if visible? (css :visibility :visible) (css :visibility :hidden))
                         (when animate? (if visible? (css :transition "left .2s,visibility") (css :transition "left .2s,visibility 0s .2s")))
                         class)
              :id navbar-dom-id
              :style (merge {:left (if visible? 0 (- width)) :width (when-not mini? width)} style)
              :role :navigation}
        [:div {:class (cx (css :display :flex :flex-direction :column :flex-grow 1 :background-color (v :bg-navbar))
                          (when-not platform/desktop-app?
                            (css :border-right-color (v :border-subtle-elevated) :border-right-width "1px" :border-right-style :solid))
                          (when (flow/<sub ::navbar/shadow-visible?) (css :box-shadow (v :shadow-navbar)))
                          (when animate? (css :transition "box-shadow .2s" "us-24ee7338")))}
         [:div {:class (cx (css :display :flex :flex-direction :column :flex-grow 1)
                           (when (and platform/desktop-app? animate?)
                             (cx (if visible? (css :opacity 1) (css :opacity 0))
                                 (if visible? (css :transition "opacity .12s 80ms") (css :transition "opacity .1s" "us-73c47e4b")))))}
          [elevated {}
           [header]
           [navbar-body]
           (when (and (not pinned?) (not mini?)) [unpinned-hover {:navbar-hover- hover}])
           [resize-handle {:right gutter}]]]]]])))

(defn navbar-and-toggle []
  (when (and (flow/<sub :app.api/logged-in?) (not platform/desktop-app?))
    [:<>
     (if (flow/<sub :red.content-size/mini?) [mobile-toggle-button] [:f> toggle-button])
     [navbar {}]]))

(defn toggle-shortcut
  "Defmod-E pins or unpins the navbar. Original: tyh (f1). The original
  leaves it to the desktop app's menu on macOS there."
  []
  (when (and (flow/<sub :app.api/logged-in?) (not (and platform/desktop-app? platform/mac?)))
    [kb/bindings {"defmod-e" #(do (flow/dispatch ::navbar/toggle-pinned) true)}]))

(defn toggle-command
  "The command that pins or unpins the navbar. Original: zyh."
  []
  [command.registry/command
   {:id :toggle-navbar :title (if (flow/<sub ::navbar/pin-navbar?) "Hide sidebar" "Show sidebar") :category :view
    :icon :sidebar-open-20 :when :kb-pred/logged-in :on-invoke-event [::navbar/toggle-pinned]}])
