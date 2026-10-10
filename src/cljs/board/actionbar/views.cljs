(ns board.actionbar.views
  "The action bar in the bottom right of a board: undo/redo, time machine,
  zoom, and the command menu and help buttons. Original: jTh/iTh
  (main.js:338545-338610), and the shared bar pieces Qme, Fme, yme, jX, gX
  (main.js:237645-237800, 458609-458700)."
  (:require ["react-dom" :as react-dom]
            [account.userevent.state :as userevent]
            [app.pane.views :as pane-views]
            [common.menu :as menu]
            [items.state.select]
            [local.sync-views :as sync-views]
            [app.api]
            [app.report.menu]
            [board.actionbar.state :as actionbar]
            [board.contextbar.views.controls]
            [board.grid.state]
            [board.history.restore]
            [board.image.crop.editing :as crop-editing]
            [board.history.state :as history]
            [board.multiplayer.state]
            [board.selection.state]
            [board.object.state]
            [board.state.access :as access]
            [board.tool.state]
            [board.undo.checkpoint.state :as checkpoint]
            [board.undo.state]
            [board.viewport.state :as viewport]
            [command.state]
            [common.button :as button]
            [common.icon]
            [items.state.access]
            [common.tooltip :as tooltip]
            [debug.sidebar.state]
            [red.content-size :as content-size]
            [red.platform]
            [red.keyboard.views :as kb]
            [red.react :as react]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

;; ---------------------------------------------------------------------------
;; Bar pieces (shared with docs and folders in the original)

(defn- notices
  "Stacked notices above the bar. Original: Fme."
  [_pane {:keys [class style]}]
  ;; Notices of the original's hosted app that have no counterpart here:
  ;; Lke (open in the desktop app: the Electron app in desktop/ loads its own
  ;; boards:// scheme and registers no link a browser could open), Dme (session
  ;; expiry: our server's session cookie is renewed on use and sends no expiry
  ;; signal), ude (app update: desktop/ updates through electron-builder, not
  ;; through the page), EXd and lme (the intro video is the original's).
  [:div {:class (cx (css :display :flex :flex-direction :column-reverse :align-items :flex-end :position :absolute
                         :gap "20px" :right "20px" :bottom "76px" :z-index 401)
                    class)
         :style style}])

(defn- bar
  "Original: yme."
  [{:keys [class style] :as props} & children]
  (into [:div (assoc (dissoc props :class :style)
                     :class (cx (css :position :absolute :left "20px" :right "20px" :bottom "20px" :display :flex
                                     :gap "20px" :justify-content :flex-end :z-index 401 :pointer-events :none
                                     :height "36px")
                                class
                                (css :user-select :none))
                     :style style)]
        children))

(defn action-bar
  "The notices and the bar. Original: Qme."
  [{:keys [viewport-key] :as props} & children]
  (let [pane (:pane (react/use-context pane-views/pane-context))]
    [:<>
     (when-not (:embed? viewport-key) [notices pane nil])
     (into [bar (dissoc props :viewport-key)] children)]))

(defn group
  "[group props? & buttons]: buttons joined into one rounded box. Original: jX."
  [& args]
  (let [[{:keys [class style] :as props} children] (if (map? (first args)) [(first args) (rest args)] [nil args])]
    (into [:div (assoc (dissoc props :class :style)
                     :class (cx (css :display :flex :background-color (v :bg-actionbar) :box-shadow (v :shadow-subtler)
                                     :border-radius "6px")
                                class)
                     :style style)]
          children)))

(defn action-button
  "A button in a group. :left? / :right? round the matching corners (a button
  that is not :left? has a divider on its left). Original: gX."
  [{:keys [disabled? tooltip tooltip-alignment active? tracking-name keybind ref right? shortcut on-click style left? id
           class sprite-icon]}
   & children]
  (let [click (fn [& args]
                (when tracking-name
                  (flow/dispatch ::userevent/track :button-click {:context :actionbar :name tracking-name}))
                (when on-click (apply on-click args)))]
    [tooltip/tooltip {:tooltip tooltip :shortcut shortcut :alignment (or tooltip-alignment :top) :distance 10}
     [button/flat-button
      {:class (cx (css :height "36px")
                  (if left? (css :width "36px") (css :width "37px"))
                  (cond
                    (and left? right?) (css :border-radius "6px")
                    left? (css :border-radius 0 :border-bottom-left-radius "6px" :border-top-left-radius "6px"
                               "us-e50f7770")
                    right? (css :border-radius 0 :border-top-right-radius "6px" :border-bottom-right-radius "6px"
                                "us-4529f0b1")
                    :else (css :border-radius 0))
                  (css :background-color (v :bg-actionbar))
                  (if active? (css :color (v :fg-accent-purple)) (css :color (v :fg-base)))
                  [(css "&:not(:disabled):hover" {:background-color (v :bg-actionbar)})
                   (css "&:not(:disabled):hover" {:color (v :fg-accent-purple)})]
                  [(css "&:disabled" {:color (v :fg-subtler)})]
                  (css :pointer-events :auto)
                  (when-not left?
                    (css :border-left-color (v :bg-canvas) :border-left-width "1px" :border-left-style :solid))
                  class)
       :style style
       :disabled? disabled?
       :id id
       :ref ref
       :aria {:label tooltip}
       :on-mouse-down #(.preventDefault %)
       :on-click click}
      (when (and keybind (not disabled?))
        [kb/bindings (zipmap (if (string? keybind) [keybind] keybind) (repeat click))])
      (when sprite-icon [button/button-icon sprite-icon])
      (when (seq children) (into [button/centered] children))]]))

;; ---------------------------------------------------------------------------
;; Board buttons

(def ^:private label-font
  (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0"))

(defn- zoom-to-content
  "Shown when no object is in view. Original: Aff."
  [{:keys [file-id] :as vk}]
  (when (and (<sub ::viewport/no-objects-in-view? vk)
             (nil? (<sub :board.tool.state/active-pri-tool))
             (not-empty (<sub :board.object.state/ordered-object-ids file-id)))
    [action-button {:on-click #(flow/dispatch ::viewport/zoom-to-content vk)
                    :shortcut "1"
                    :sprite-icon :zoom-to-content-20
                    :left? true
                    :right? true
                    :class (cx label-font (css :width :fit-content))}
     "Zoom to content"]))

(defn- undo-redo
  "Original: hTh."
  [vk]
  (when (<sub ::access/readwrite? vk)
    [group
     [action-button {:tooltip "Undo"
                     :shortcut "defmod-z"
                     :sprite-icon :undo-20
                     :tracking-name :undo
                     :left? true
                     :disabled? (not (<sub ::checkpoint/undoable-changes?))
                     :on-click #(flow/dispatch :board.undo.state/undo)}]
     [action-button {:tooltip "Redo"
                     :shortcut "shift-defmod-z"
                     :sprite-icon :redo-20
                     :tracking-name :redo
                     :right? true
                     :disabled? (not (<sub ::checkpoint/redoable-changes?))
                     :on-click #(flow/dispatch :board.undo.state/redo)}]]))

(defn- time-machine
  "Original: eTh."
  [{:keys [pane-id]}]
  [group
   [action-button {:tooltip "Time machine"
                   :sprite-icon :history-20
                   :tracking-name :time-machine
                   :left? true
                   :right? true
                   ;; The local editions keep no history (not parity runs): it needs a server (local.sync-views).
                   :on-click #(if (sync-views/enabled?)
                                (sync-views/prompt! :history (flow/sub @flow/app-db :items.state.select/item-id))
                                (flow/dispatch ::history/enter-history-mode pane-id))}]])

;; ---------------------------------------------------------------------------
;; History mode (the time machine's bar). Original: PSh with KSh, NSh, BSh,
;; CSh, DSh, ESh and HSh.

(defn- change-title [{:keys [time]}]
  (when time (.toLocaleString (js/Date. time))))

(defn- timeline
  "The changes as one bar per run by one person; the selected one is lit.
  Original: BSh (the timeline) with its segments."
  [{:keys [pane-id]}]
  (let [segments (<sub ::history/timeline-segments pane-id)
        selected (<sub ::history/selected-ktag pane-id)
        hover (<sub ::history/hover-ktag pane-id)
        unavailable? (<sub ::history/unavailable? pane-id)
        loading? (<sub ::history/loading? pane-id)]
    [group {:data-wc "history-timeline" :class (cx (css :position :relative))
            :style {:align-items "center" :gap "3px" :padding "0 12px" :height "36px" :min-width "120px"
                    :max-width "50vw" :overflow-x "auto" :pointer-events "auto" :font-size "13px"}}
     (cond
       (seq segments)
       (for [{:keys [ktags start]} segments
             :let [last-ktag (peek ktags)
                   on? (contains? (set ktags) selected)]]
         ^{:key last-ktag}
         [:button {:type "button" :title (change-title {:time start})
                   :aria-label (str "Changes at " (change-title {:time start}))
                   :aria-pressed on?
                   :on-click #(flow/dispatch ::history/select-change pane-id last-ktag)
                   :on-mouse-enter #(flow/dispatch ::history/set-hover-ktag pane-id last-ktag)
                   :on-mouse-leave #(flow/dispatch ::history/reset-hover pane-id)
                   :style {:flex "none" :width "8px" :height "20px" :border-radius "2px" :border 0 :cursor "pointer"
                           :padding 0
                           :background-color (if (or on? (= hover last-ktag))
                                               "var(--us-fg-accent-purple-4f1c4388)"
                                               "var(--us-fg-subtler-5522f09d)")}}])
       unavailable? "History is not available yet"
       loading? "Loading history…"
       :else "No changes yet")
     (when (<sub ::history/restricted-change? pane-id)
       [:span {:style {:white-space "nowrap" :margin-left "8px"}}
        (str "Beyond your plan's " (<sub ::history/history-limit-days pane-id) "-day history")])
     ;; The hovered change's time and author's name hover above the bar.
     (when-let [change (some #(when (= hover (:ktag %)) %) (<sub ::history/changes pane-id))]
       [:div {:data-wc "time-machine-change-timestamp"
              :style {:position "absolute" :bottom "44px" :left "0" :white-space "nowrap" :padding "4px 8px"
                      :border-radius "6px" :font-size "12px" :pointer-events "none"
                      :background-color "var(--us-fg-subtler-5522f09d)" :color "#fff"}}
        (change-title change)])]))

(defn history-panel
  "The bar of history mode: load older, the timeline, step and play, show the
  current state, close. Original: PSh. The board's restore and copy events are
  the default; a doc's time machine passes its own, and `noun` (\"doc\") for
  the tooltips."
  [{:keys [pane-id restore-event fork-event noun hide-current-state?]
    :or {restore-event :board.history.state/restore-snapshot fork-event :board.history.state/fork-snapshot
         noun "board"}}]
  (let [older? (<sub ::history/can-load-older-page? pane-id)
        newer? (<sub ::history/can-load-newer-page? pane-id)
        selected? (some? (<sub ::history/selected-ktag pane-id))
        first? (<sub ::history/first-change-selected? pane-id)
        last? (<sub ::history/last-change-selected? pane-id)
        playing? (<sub ::history/playing? pane-id)
        current? (<sub ::history/show-current-state? pane-id)
        empty? (empty? (<sub ::history/changes pane-id))]
    [:<>
     [group [action-button {:tooltip "Load older history" :sprite-icon :actionbar-load-older-20 :left? true
                            :disabled? (not older?)
                            :on-click #(flow/dispatch ::history/load-older-page pane-id)}]
            [action-button {:tooltip "Load newer history" :sprite-icon :actionbar-load-newer-20 :right? true
                            :disabled? (not newer?)
                            :on-click #(flow/dispatch ::history/load-newer-page pane-id)}]]
     [timeline {:pane-id pane-id}]
     [group
      [action-button {:tooltip "Previous change" :sprite-icon :chevron-left-20 :left? true :disabled? (or empty? first?)
                      :on-click #(flow/dispatch ::history/select-prev-change pane-id)}]
      [action-button {:tooltip "Next change" :sprite-icon :chevron-right-20 :right? true :disabled? (or empty? last?)
                      :on-click #(flow/dispatch ::history/select-next-change pane-id)}]]
     [group
      [action-button {:tooltip (if playing? "Pause" "Play") :left? true :right? true :disabled? (or empty? last?)
                      :sprite-icon (if playing? :actionbar-pause-20 :actionbar-play-20)
                      :on-click #(flow/dispatch ::history/set-playing pane-id (not playing?))}]]
     (when-not hide-current-state?
       [group
        [action-button {:tooltip (if current? "Hide current state" "Show current state")
                        :sprite-icon :actionbar-current-state-20 :left? true :right? true :active? current?
                        :on-click #(flow/dispatch ::history/set-show-current-state pane-id (not current?))}]])
     [group
      [action-button {:tooltip (str "Restore this version of the " noun) :left? true :disabled? (not selected?)
                      :class (cx label-font (css :width :fit-content))
                      :on-click #(flow/dispatch restore-event pane-id)}
       "Restore"]
      [action-button {:tooltip (str "Make a new " noun " of this version") :right? true :disabled? (not selected?)
                      :class (cx label-font (css :width :fit-content))
                      :on-click #(flow/dispatch fork-event pane-id)}
       "Copy"]]
     [group
      [action-button {:tooltip "Close" :left? true :right? true :class (cx label-font (css :width :fit-content))
                      :on-click #(flow/dispatch ::history/exit-history-mode pane-id)}
       "Close"]]]))

(defn menu-switch
  "A green switch drawn in an elevated menu item (the item toggles it).
  Original: $W.fW with :tag :span, size :m and tint :green."
  [on?]
  [:span {:aria-hidden true
          :class (cx "us-22e00d6b us-9d025e6c"
                     (if on?
                       "us-093c43a6 us-142dd59f"
                       [(css :background-color (v :bg-switch-track-elevated))
                        (css ".us-ba667637:hover &" {:background-color (v :bg-switch-hover-elevated)})])
                     (css :position :absolute :right "10px" :top "5px"))}
   [:span {:aria-hidden true
           :class (cx "us-8cc3897d" (css :background-color (v :bg-switch-thumb-elevated))
                      (when on? (css :transform "translate(100%)")))}]])

(defn- zoom-menu
  "Original: the menu in YSh (RSh, TSh, VSh)."
  [vk]
  (let [zoom (<sub ::viewport/zoom vk)
        hide-cursors? (<sub :board.multiplayer.state/hide-multiplayer-setting)
        hide-grid? (<sub :board.grid.state/hide-grid? vk)
        level (fn [title z shortcut]
                ^{:key title}
                [menu/menu-item {:title [[:div [:div {:class (cx "us-29a0b051 us-329a7c91 us-49cc43dd us-03ead266 us-d7b88adf us-e018e92a us-6dd6b2d7"
                                                            (if (= z zoom) "us-742ef085" "us-7ab811db"))}]
                                     title]]
                            :shortcut (when shortcut [shortcut])
                            :on-click #(flow/dispatch ::viewport/update-zoom vk z)}])]
    [board.contextbar.views.controls/popover {:class "us-366ec544 us-63afd5f5 us-9079edff contextbar-theme-dark"}
     [menu/menu-item {:title [[:div "Show cursors" [:span {:class "us-0667affb"} " (for you)"]] [menu-switch (not hide-cursors?)]]
                 :class "us-423e9a01" :icon :multiplayer-cursor-mix-20
                 :on-click #(flow/dispatch :board.multiplayer.state/set-hide-multiplayer (not hide-cursors?))}]
     [menu/menu-separator]
     [menu/menu-item {:title [[:div "Snap to grid"] [menu-switch (not hide-grid?)]] :icon :obj-snap-to-grid-20
                 :on-click #(flow/dispatch :board.grid.state/set-hide-grid (not hide-grid?))}]
     [menu/menu-separator]
     [menu/menu-item {:title ["Zoom to content"] :shortcut ["1"] :icon :zoom-to-content-20
                 :on-click #(flow/dispatch ::viewport/zoom-to-content vk)}]
     (when (<sub ::access/readwrite? vk)
       [menu/menu-item {:title ["Zoom to selection"] :shortcut ["2"] :icon :zoom-to-selection-two-tone-20
                   :on-click #(flow/dispatch :board.selection.state/zoom-to-selection vk)}])
     [menu/menu-separator]
     (level "50%" 2 "5")
     (level "70%" 1.43 "7")
     (level "100%" 1 "0")
     (level "150%" 0.66 nil)
     (level "200%" 0.5 nil)]))

(defn- zoom-percent
  "The zoom as a percentage: a component of its own, so that zooming renders
  the label, not the button around it with its tooltip."
  [vk]
  (str (js/Math.round (/ 100 (<sub ::viewport/zoom vk))) "%"))

(defn- zoom-level
  "The zoom percentage; opens the zoom menu. Original: YSh."
  [vk]
  (r/with-let [open? (r/atom false)
               toggle! #(board.contextbar.views.controls/toggle-on-click % open?)]
    [:div {:class (css :position :relative)}
     [action-button {:class (cx (cx label-font (css :padding-block "9px")) (css :width "56px"))
                     :tooltip (when-not @open? "Zoom")
                     :shortcut (when-not @open? "defmod-scroll")
                     :on-click toggle!}
      [zoom-percent vk]]
     (when @open? [zoom-menu vk])]))

(defn- zoom
  "Original: aTh."
  [vk]
  [group {:class (css :pointer-events :all)}
   [action-button {:tooltip "Zoom out"
                   :shortcut "-"
                   :sprite-icon :actionbar-zoom-out-20
                   :tracking-name :zoom-out
                   :left? true
                   :disabled? (not (<sub ::viewport/can-zoom-out? vk))
                   :on-click #(flow/dispatch ::viewport/zoom-out vk)}]
   [zoom-level vk]
   [action-button {:tooltip "Zoom in"
                   :shortcut "="
                   :sprite-icon :actionbar-zoom-in-20
                   :tracking-name :zoom-in
                   :right? true
                   :disabled? (not (<sub ::viewport/can-zoom-in? vk))
                   :on-click #(flow/dispatch ::viewport/zoom-in vk)}]])

(defn- command-menu-button
  "Original: Ime."
  [{:keys [left? right?]}]
  [action-button {:tooltip "Open command menu"
                  :shortcut "defmod-k"
                  :sprite-icon :lightning-20
                  :tracking-name :cmd-menu
                  :active? false
                  :left? left?
                  :right? right?
                  :on-click #(flow/dispatch :command.state/open-cmd-menu)}])

(defn- body-portal
  "Renders its children into document.body. Original: YP with document.body."
  [props]
  (let [children (.-children props)]
    ;; React passes a lone child as itself, several as an array.
    (react-dom/createPortal (r/as-element (into [:<>] (if (array? children) children [children]))) js/document.body)))

(defn- help-menu-position
  "Above the help button, aligned to its right edge. Original: hhe."
  [^js rect]
  {:bottom (+ (- js/window.innerHeight (.-y rect)) 14)
   :right (- js/window.innerWidth (+ (.-x rect) (.-width rect)))})

(defn- help-menu
  "Original: fhe. The local build renders its rows bare; with a server they
  sit in a menu above the button (where the hosted build puts them), with
  the report row (Tde) at the end."
  [anchor-rect]
  (let [rows [:<>
              [menu/menu-item {:title ["Boards"] :disabled? true}]
              [menu/menu-separator]
              [menu/menu-item {:title ["Backups: My boards → More"] :disabled? true}]]]
    (if (and (app.api/server-mode?) anchor-rect)
      [:> body-portal
       [board.contextbar.views.controls/popover {:class (css :position :fixed :z-index 1000)
                                                 :style (help-menu-position anchor-rect)}
        rows
        [menu/menu-separator]
        [app.report.menu/report-menu-item]]]
      [:> body-portal rows])))

(defn- help-button
  "Original: Kme."
  [{:keys [left? right?]}]
  (r/with-let [open? (r/atom false) anchor (r/atom nil)]
    [:<>
     [action-button {:tooltip (when-not @open? "Help & feedback")
                     :sprite-icon :question-mark-20
                     :tracking-name :help-menu
                     :active? @open?
                     :left? left?
                     :right? right?
                     :on-click (fn [^js e]
                                 (reset! anchor (.getBoundingClientRect (.-currentTarget e)))
                                 (board.contextbar.views.controls/toggle-on-click e open? :hide-on-escape? true))}]
     (when @open? [help-menu @anchor])]))

(defn help
  "Original: Lme."
  []
  [group [command-menu-button {:left? true :right? false}] [help-button {:left? false :right? true}]])

(defn- board-action-bar
  "Original: iTh."
  [{:keys [file-id] :as vk}]
  ;; While an image is cropped the undo, zoom-to-content and time machine buttons hide (the
  ;; reference shows the zoom and help only). The history panel (PSh) takes the undo and time
  ;; machine buttons' place in history mode.
  (let [cropping? (boolean (<sub ::crop-editing/editing))
        mini? (<sub ::content-size/mini?)
        narrow? (pane-views/narrower-than? 525)
        narrower? (pane-views/narrower-than? 375)
        history? (<sub ::history/history-mode? (:pane-id vk))]
    [:f> action-bar {:viewport-key vk}
     (when history? [history-panel vk])
     [:<>
      (when-not (or narrow? history? cropping?) [zoom-to-content vk])
      ;; wVf (template guidance tips) belongs to the templates service's
      ;; gallery; the user's own templates have no tips.
      (when-not (or narrower? history? cropping?) [undo-redo vk])]
     (when (and (not mini?) (not history?) (not cropping?) (<sub :items.state.access/can-write-content? file-id))
       ;; The original also requires :file.state.access/can-access-history? (Jlc: a persisted file, for
       ;; owners or signed-in users, with the history feature); the server log gives every editor that.
       [time-machine vk])
     [zoom vk]
     (when-not mini? [help])]))

(defn actionbar
  "Original: jTh."
  [vk]
  (when (<sub ::actionbar/show-actionbar? vk)
    [:f> board-action-bar vk]))

(defn modal-help
  "The help button (and with :cmd-menu? the command menu button) kept above
  an open modal. Original: Ome. (The original also leaves room for a debug
  panel's width, eWd, which the local app lacks.)"
  [{:keys [class style cmd-menu?]}]
  (let [d (or (<sub :debug.sidebar.state/current-sidebar-width) 0)
        g (if red.platform/desktop-app? 6 0)]
    [bar {:class (cx (css :position :fixed) class) :style (merge {:right (+ 20 d g) :bottom (+ 20 g)} style)}
     (if cmd-menu?
       [group [command-menu-button {:left? true :right? false}] [help-button {:left? false :right? true}]]
       [group [help-button {:left? true :right? true}]])]))
