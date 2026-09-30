(ns board.actionbar.views
  "The action bar in the bottom right of a board: undo/redo, time machine,
  zoom, and the command menu and help buttons. Original: jTh/iTh
  (main.js:338545-338610), and the shared bar pieces Qme, Fme, yme, jX, gX
  (main.js:237645-237800, 458609-458700)."
  (:require [account.userevent.state :as userevent]
            [app.pane.views :as pane-views]
            [board.actionbar.state :as actionbar]
            [board.object.state]
            [board.state.access :as access]
            [board.undo.checkpoint.state :as checkpoint]
            [board.viewport.state :as viewport]
            [common.button :as button]
            [items.state.access]
            [common.tooltip :as tooltip]
            [red.content-size :as content-size]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

;; ---------------------------------------------------------------------------
;; Bar pieces (shared with docs and folders in the original)

(defn- notices
  "Stacked notices above the bar. Original: Fme."
  [_pane {:keys [class style]}]
  ;; TODO(port): Lke (open in desktop app), Dme (session expiry), ude (app
  ;; update), EXd, lme (intro video). None applies to the local app yet.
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

(defn- action-bar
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
  [{:keys [disabled? tooltip active? tracking-name ref right? shortcut on-click style left? id class sprite-icon]}
   & children]
  [tooltip/tooltip {:tooltip tooltip :shortcut shortcut :alignment :top :distance 10}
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
     :on-click (fn [& args]
                 (when tracking-name
                   (flow/dispatch ::userevent/track :button-click {:context :actionbar :name tracking-name}))
                 (when on-click (apply on-click args)))}
    ;; TODO(port): :keybind registers a keyboard binding (IW) while enabled.
    (when sprite-icon [button/button-icon sprite-icon])
    (when (seq children) (into [button/centered] children))]])

;; ---------------------------------------------------------------------------
;; Board buttons

(def ^:private label-font
  (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0"))

(defn- zoom-to-content
  "Shown when no object is in view. Original: Aff."
  [{:keys [file-id] :as vk}]
  (when (and (<sub ::viewport/no-objects-in-view? vk)
             ;; TODO(port): and no primary tool active (:board.tool.state/active-pri-tool).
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
                     ;; TODO(port): dispatch board.undo.state/undo.
                     :on-click (fn [] nil)}]
     [action-button {:tooltip "Redo"
                     :shortcut "shift-defmod-z"
                     :sprite-icon :redo-20
                     :tracking-name :redo
                     :right? true
                     :disabled? (not (<sub ::checkpoint/redoable-changes?))
                     ;; TODO(port): dispatch board.undo.state/redo.
                     :on-click (fn [] nil)}]]))

(defn- time-machine
  "Original: eTh."
  [_vk]
  [group
   [action-button {:tooltip "Time machine"
                   :sprite-icon :history-20
                   :tracking-name :time-machine
                   :left? true
                   :right? true
                   ;; TODO(port): :board.history.state/enter-history-mode (pane-id).
                   :on-click (fn [] nil)}]])

(defn- zoom-level
  "The zoom percentage; opens the zoom menu. Original: YSh."
  [vk]
  ;; TODO(port): the zoom menu ($W.AQ): zoom to content/selection, snapping, fixed levels.
  [:div {:class (css :position :relative)}
   [action-button {:class (cx (cx label-font (css :padding-block "9px")) (css :width "56px"))
                   :tooltip "Zoom"
                   :shortcut "defmod-scroll"}
    (str (js/Math.round (/ 100 (<sub ::viewport/zoom vk))) "%")]])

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
                  ;; TODO(port): :command.state/open-cmd-menu.
                  :on-click (fn [] nil)}])

(defn- help-button
  "Original: Kme."
  [{:keys [left? right?]}]
  ;; TODO(port): the help & feedback menu (fhe) in a portal while open.
  [action-button {:tooltip "Help & feedback"
                  :sprite-icon :question-mark-20
                  :tracking-name :help-menu
                  :active? false
                  :left? left?
                  :right? right?
                  :on-click (fn [] nil)}])

(defn- help
  "Original: Lme."
  []
  [group [command-menu-button {:left? true :right? false}] [help-button {:left? false :right? true}]])

(defn- board-action-bar
  "Original: iTh."
  [{:keys [file-id] :as vk}]
  ;; TODO(port): history mode (:board.history.state/history-mode?) and image
  ;; cropping hide most buttons; the history panel (PSh) shows for owners.
  (let [mini? (<sub ::content-size/mini?)
        narrow? (pane-views/narrower-than? 525)
        narrower? (pane-views/narrower-than? 375)]
    [:f> action-bar {:viewport-key vk}
     [:<>
      (when-not narrow? [zoom-to-content vk])
      ;; TODO(port): wVf (template guidance tips) when objects are in view.
      (when-not narrower? [undo-redo vk])]
     (when (and (not mini?) (<sub :items.state.access/can-write-content? file-id))
       ;; TODO(port): the original also requires :file.state.access/can-access-history?.
       [time-machine vk])
     [zoom vk]
     (when-not mini? [help])]))

(defn actionbar
  "Original: jTh."
  [vk]
  (when (<sub ::actionbar/show-actionbar? vk)
    [:f> board-action-bar vk]))
