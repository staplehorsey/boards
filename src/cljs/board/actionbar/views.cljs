(ns board.actionbar.views
  "The action bar in the bottom right of a board: undo/redo, time machine,
  zoom, and the command menu and help buttons. Original: jTh/iTh
  (main.js:338545-338610), and the shared bar pieces Qme, Fme, yme, jX, gX
  (main.js:237645-237800, 458609-458700)."
  (:require ["react-dom" :as react-dom]
            [account.avatar.state]
            [account.userevent.state :as userevent]
            [app.views.snacks]
            [common.avatar]
            [common.elevated]
            [app.pane.views :as pane-views]
            [common.menu :as menu]
            [items.state.select]
            [local.sync-views :as sync-views]
            [app.api]
            [app.report.menu]
            [board.actionbar.state :as actionbar]
            [board.contextbar.views.controls]
            [board.grid.state]
            [board.history.hide]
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
        ;; (A key's handler is given no event: the click's is one with the key's shift, which the
        ;; step buttons read.)
        [kb/bindings (into {} (for [k (if (string? keybind) [keybind] keybind)]
                                [k #(click #js {:shiftKey (.startsWith k "shift-")})]))])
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
;; CSh, DSh, ESh and HSh, and the timeline's parts ($Yi, aZi, YYi, JYi/IYi,
;; BYi/wYi, vYi with lYi; main.js:338057-338470, 501207-501300).

(defn- sorted-ktags
  "The changes' ktags, oldest first."
  [pane-id]
  (vec (sort (map :ktag (<sub ::history/changes pane-id)))))

(defn- ktag-pos
  "Where change `ktag` sits on the timeline, 0 (oldest) to 1 (newest).
  Original: rSh (by ktag; here by the change's place among those loaded)."
  [ktags ktag reverse?]
  (let [n (count ktags)
        i (or (first (keep-indexed (fn [i k] (when (= k ktag) i)) ktags)) 0)]
    (if (< 1 n) (/ i (dec n)) (if reverse? 1 0))))

(defn- pos-ktag
  "The change at timeline position `x` (0 to 1). Original: sSh."
  [ktags x]
  (when (seq ktags)
    (nth ktags (js/Math.round (* x (dec (count ktags)))))))

(defn- frac
  "The pointer's place along element `el`, 0 to 1. Original: UXi."
  [^js el ^js e]
  (let [r (.getBoundingClientRect el)]
    (max 0 (min 1 (/ (- (.-clientX e) (.-left r)) (max 1 (.-width r)))))))

(defn- x-of
  "The playhead's left for position `pos` on element `el` (its 16px fit in).
  Original: SXi."
  [^js el pos]
  (* pos (- (.-width (.getBoundingClientRect el)) 16)))

(defn- transition
  "Original: NXi."
  [speed]
  (if speed (str speed "ms linear") "100ms"))

(defn- progress-track
  "The 4px track with the runs of changes drawn in their authors' colors.
  Original: YYi (the track and how much is loaded) with JYi/IYi (the runs)."
  [pane-id ktags]
  ;; Until the whole log is in (or while it can't be read) a gel runs along the track.
  (let [loading? (<sub ::history/loading? pane-id)
        reverse? (<sub ::history/reverse-mode? pane-id)
        n (count ktags)
        index (zipmap ktags (range))
        segments (history/timeline-segments (sort-by :ktag (<sub ::history/changes pane-id)))]
    [:div {:data-wc "time-machine-history-progress" :aria-busy loading?
           :class (css :position :absolute :width "100%" :height "4px" :top "16px" :left 0 :padding-inline "8px"
                       :border-radius "2px" :overflow :hidden)}
     [:div {:class (css :height "4px" :background-color (v :bg-accent-gray) :position :relative :overflow :hidden
                        :border-radius "2px")}
      (when loading?
        [:div {:class (cx (css :position :absolute :top 0 :height "4px" :width "15%"
                               :background-image "linear-gradient(90deg, transparent, var(--gel-purple-strong), transparent)")
                          (if reverse?
                            (css :animation "3s ease-in-out infinite us-718cf626")
                            (css :animation "3s ease-in-out infinite us-009117a0")))}])
      [:div {:class (cx (css :position :absolute :top 0) (if reverse? (css :right 0) (css :left 0))
                        (css :height "4px" :background-color (v :bg-theme-purple-subtle)))
             :style {:width (if loading? "0%" "100%")}}]
      ;; Original: JYi (as wide as what is loaded, from the newest end looking back).
      (let [loaded (if loading? 0 100)]
        [:svg {:class (css :position :absolute :height "100%")
               :style (merge {:width (str loaded "%")} (if reverse? {:right 0} {:left 0}))}
         (for [{:keys [ktags user-id]} segments
               :let [start (/ (index (first ktags) 0) n)
                     width (/ (count ktags) n)]]
           ^{:key (first ktags)}
           [:rect {:data-wc "history-segment" :x (str (* 100 start) "%") :width (str (* 100 width) "%") :y 0 :height "100%"
                   :style {:fill (board.multiplayer.state/user-color user-id)}}])])]]))

(defn- playhead
  "Original: wYi."
  [{:keys [x class speed]}]
  [:div {:class (cx (css :position :absolute :width "16px" :height "16px" :border-radius "8px" :top "10px" :left 0
                         :z-index 5 "us-51a8d203 us-c72b2fa2")
                    ;; A larger target around it.
                    [(css "&:before" {:content "\"\""}) (css "&:before" {:position :absolute})
                     (css "&:before" {:top "-30px"}) (css "&:before" {:left "-16px"})
                     (css "&:before" {:width "48px"}) (css "&:before" {:height "50px"})]
                    class)
         :style {:transform (str "translateX(" x "px)") :transition (transition speed)}}])

(defn- change-card
  "The hovered (or else the selected) change: when, by whom, and Restore and
  Fork. Original: vYi with lYi."
  [{:keys [pane-id el ktags reverse? restore-event fork-event noun]}]
  (let [changes (<sub ::history/changes pane-id)
        selected (<sub ::history/selected-change pane-id)
        hover (let [k (<sub ::history/hover-ktag pane-id)] (some #(when (= k (:ktag %)) %) changes))
        change (or hover selected)]
    (when (and el change)
      (let [other? (and hover (not= (:ktag hover) (:ktag selected)))
            x (js/Math.round (- (x-of el (ktag-pos ktags (:ktag change) reverse?)) 127))
            speed (when-not other? (when (<sub ::history/playing? pane-id) (* 1000 (/ 1 (<sub ::history/speed pane-id)))))
            author (<sub :account.avatar.state/service-avatar (:user-id change))
            restricted? (<sub ::history/restricted-change? pane-id)]
        [board.contextbar.views.controls/popover
         {:size :medium :arrow-pos :bottom
          :class (css :position :absolute :bottom "44px" :left "-13px" :width "300px" :pointer-events :auto :display :flex
                      :flex-direction :column :gap "10px" :padding-block "16px" :padding-inline "20px" :text-align :left)
          :style {:transform (str "translateX(" (max x -10) "px)") :transition (transition speed)}}
         [:div {:class (css :display :flex :align-items :center :color (v :fg-base-elevated) :height "24px"
                            :white-space :nowrap :justify-content :space-between)}
          [:div {:data-wc "time-machine-change-timestamp" :class (css :display :flex :flex-direction :column :text-align :left)}
           [:div {:class (css :font-size "13px" :font-weight 700)} (<sub :app.views.snacks/humanize (:time change))]
           [:div {:class (css :color (v :fg-subtle-elevated) :font-size "13px" :margin-top "-2px")}
            (.toLocaleString (js/Date. (:time change)))]]
          (when author
            [:div {:class (css :display :flex :align-items :center)}
             [common.avatar/avatar {:avatar (assoc author :user-id (:user-id change)) :size 24
                                    :class (css :margin-right "4px" :margin-left "12px")}]
             [:span {:class (css :font-size "13px" :font-weight 400 :overflow :hidden :text-overflow :ellipsis)}
              (:name author)]])]
         (when restricted?
           [:div {:class (css :border-top-color (v :border-subtler-elevated) :border-top-width "1px" :border-top-style :solid
                              :margin-top "6px" :padding-top "12px")}
            (str "Beyond your plan's " (<sub ::history/history-limit-days pane-id) "-day history")])
         (when-not (or restricted? other? (not (<sub :items.state.access/can-write-content?
                                                     (<sub :items.state.select/item-id))))
           ;; In the card's elevated colors (the original's $W.PP).
           [common.elevated/elevated {}
            [:div {:class (css :display :flex :gap "10px")}
            [button/styled-button {:size :xxs :class (css :flex 1) :aria {:label (str "Restore this version of the " noun)}
                                   :on-click #(flow/dispatch restore-event pane-id)}
             [button/button-icon :restore-20] [button/centered "Restore"]]
            [button/styled-button {:size :xxs :class (css :flex 1) :aria {:label (str "Make a new " noun " of this version")}
                                   :on-click #(flow/dispatch fork-event pane-id)}
             [button/button-icon :split-20] [button/centered "Fork"]]]])]))))

(defn- timeline
  "The changes along a track: hover one to see it, press or drag to pick it.
  Original: BSh ($Yi holding aZi with the track and the playheads, and vYi)."
  [{:keys [pane-id] :as props}]
  (r/with-let [el- (r/atom nil) listeners (atom nil)
               stop! (fn [] (doseq [[t f] @listeners] (js/window.removeEventListener t f)) (reset! listeners nil))]
    (let [_ (<sub :red.content-size/viewport-size)
          ktags (sorted-ktags pane-id)
          reverse? (<sub ::history/reverse-mode? pane-id)
          el @el-
          selected (<sub ::history/selected-ktag pane-id)
          hover (<sub ::history/hover-ktag pane-id)
          speed (when (<sub ::history/playing? pane-id) (* 1000 (/ 1 (<sub ::history/speed pane-id))))
          select! (fn [^js e] (when-let [k (and @el- (pos-ktag ktags (frac @el- e)))]
                                (flow/dispatch ::history/select-change pane-id k)))]
      [:div {:data-wc "history-timeline" :class (css :height "36px" :flex-grow 1 :padding-inline "10px")}
       [:div {:class (css :position :relative :height "36px")}
        [:div {:ref #(reset! el- %)
               :class (css :height "36px" :display :flex :cursor :pointer :pointer-events :auto)
               :on-mouse-move (fn [e] (when-let [k (and @el- (pos-ktag ktags (frac @el- e)))]
                                        (flow/dispatch ::history/set-hover-ktag pane-id k)))
               :on-mouse-leave #(flow/dispatch ::history/reset-hover pane-id)
               :on-mouse-down (fn [e]
                                (stop!)
                                (select! e)
                                (reset! listeners {"mousemove" select! "mouseup" stop!})
                                (doseq [[t f] @listeners] (js/window.addEventListener t f)))}
         [progress-track pane-id ktags]
         (when el
           [:div {:class (css :position :relative)}
            ^{:key "sel"} [playhead {:x (x-of el (if selected (ktag-pos ktags selected reverse?) (if reverse? 1 0)))
                                     :speed speed
                                     :class (if (<sub ::history/selected-snapshot pane-id)
                                              (css :background-color (v :bg-accent-purple))
                                              (css :background-color (v :bg-accent-gray-alt)))}]
            (when hover
              ^{:key "hov"} [playhead {:x (x-of el (ktag-pos ktags hover reverse?))
                                       :class (css :background-color (v :bg-accent-purple) :opacity ".35")}])])]
        (when (<sub ::history/unavailable? pane-id)
          ;; (Not a gel that runs for ever: it says so, and can try again.)
          [:div {:data-wc "history-unavailable"
                 :class (css :position :absolute :inset 0 :display :flex :align-items :center :justify-content :center
                             :gap "8px" :font-size "12px" :color (v :fg-subtle) :pointer-events :auto)}
           "The history couldn't be loaded."
           [:button {:type "button" :class (css :color (v :fg-accent-purple) :font-weight 500 :cursor :pointer)
                     :on-click #(flow/dispatch ::history/retry-loading pane-id)}
            "Try again"]])
        [change-card (assoc props :el el :ktags ktags :reverse? reverse?)]]])
    (finally (stop!))))

(defn history-panel
  "The bar of history mode, one group: load older and newer (looking back),
  the timeline, play, previous and next step, the current state, close.
  Original: PSh. The board's restore and fork events are the default; a doc's
  time machine passes its own, and `noun` (\"doc\") for the buttons' labels."
  [{:keys [pane-id restore-event fork-event noun hide-current-state?]
    :or {restore-event :board.history.state/restore-snapshot fork-event :board.history.state/fork-snapshot
         noun "board"}}]
  (let [reverse? (<sub ::history/reverse-mode? pane-id)
        playing? (<sub ::history/playing? pane-id)
        current? (<sub ::history/show-current-state? pane-id)
        divider (css :border-right-color (v :bg-canvas) :border-right-width "1px" :border-right-style :solid)]
    [:div {:class (css :display :flex :flex-grow 1)}
     [group {:class (css :margin-right 0 :flex-grow 1)}
      (when reverse?
        [action-button {:tooltip "Load older history" :sprite-icon :actionbar-load-older-20 :tracking-name :history-load-older
                        :left? true :class divider :disabled? (not (<sub ::history/can-load-older-page? pane-id))
                        :on-click #(flow/dispatch ::history/load-older-page pane-id)}])
      (when reverse?
        [action-button {:tooltip "Load newer history" :sprite-icon :actionbar-load-newer-20 :tracking-name :history-load-newer
                        :left? true :class divider :disabled? (not (<sub ::history/can-load-newer-page? pane-id))
                        :on-click #(flow/dispatch ::history/load-newer-page pane-id)}])
      [timeline {:pane-id pane-id :restore-event restore-event :fork-event fork-event :noun noun}]
      [action-button {:tooltip (if playing? "Pause" "Play") :tracking-name (if playing? :history-pause :history-play)
                      :sprite-icon (if playing? :actionbar-pause-20 :actionbar-play-20)
                      :on-click #(flow/dispatch ::history/set-playing pane-id (not playing?))}]
      [action-button {:tooltip "Previous step" :shortcut ["<"] :keybind ["," "shift-,"] :sprite-icon :chevron-left-16
                      :tracking-name :history-prev
                      :disabled? (or (empty? (<sub ::history/changes pane-id)) (<sub ::history/first-change-selected? pane-id))
                      :on-click (fn [^js e] (flow/dispatch (if (.-shiftKey e) ::history/select-first-change ::history/select-prev-change)
                                                           pane-id))}]
      [action-button {:tooltip "Next step" :shortcut [">"] :keybind ["." "shift-."] :sprite-icon :chevron-right-16
                      :tracking-name :history-next
                      :disabled? (or (empty? (<sub ::history/changes pane-id)) (<sub ::history/last-change-selected? pane-id))
                      :on-click (fn [^js e] (flow/dispatch (if (.-shiftKey e) ::history/select-last-change ::history/select-next-change)
                                                           pane-id))}]
      (when-not hide-current-state?
        [action-button {:tooltip (if current? "Hide current state" "Show current state")
                        :sprite-icon :actionbar-current-state-20 :tracking-name :history-current-state :active? current?
                        :on-click #(flow/dispatch ::history/set-show-current-state pane-id (not current?))}])
      [action-button {:tooltip "Close" :shortcut ["Esc"] :keybind "esc" :sprite-icon :close-16 :tracking-name :history-close
                      :right? true :on-click #(flow/dispatch ::history/exit-history-mode pane-id)}]]]))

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
