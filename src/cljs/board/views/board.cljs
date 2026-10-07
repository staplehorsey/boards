(ns board.views.board
  "A board in a pane: resolves its viewport key, then renders the viewport
  and board chrome. Original: c8h/b8h/V7h/U7h (main.js:345121-345160)."
  (:require [board.views.cmd :as board-cmd]
            [board.plan.stack.views :as stack-views]
            [board.plan.stack.panel-state :as stack-panel]
            [app.keyboard.state :as keyboard]
            [app.pane.views :as pane-views]
            [board.comment.sidebar :as comment-sidebar]
            [common.backlinks.views :as backlinks]
            [board.comment.state :as comments]
            [board.canvas.state]
            [debug.sidebar.state]
            [board.editor.state]
            [board.history.state :as history]
            [board.input.state]
            [board.selection.state]
            [items.state.access]
            [board.object.state.default-style :as default-style]
            [board.present.primary.state]
            [board.present.state]
            [board.sidebar.templates.state :as templates]
            [board.sidebar.templates.views]
            [board.toolbar.mode.state :as mode]
            [board.object.state]
            [board.viewport.state :as viewport]
            [board.viewport.scrollbar.views :as scrollbar-views]
            [board.viewport.views :as viewport-views]
            [command.registry :as registry]
            [file.views.cmd :as cmd]
            [file.views.content :as content]
            [reagent.core :as r]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

;; Focuses the comment that is selected when the board opens (a comment link,
;; /<board>-comment-<id>, a notification, names it). Original: D6h.
(flow/reg-event ::focus-selected-item (fn [db vk] (comments/focus-selected db vk)))

(defn- zoom-to-initial-object
  "Zooms to the object a link pointed at once the canvas is ready. Original: V7h."
  [vk]
  (let [object (<sub :board.object.state/initial-zoom-object (:file-id vk))
        ready? (<sub ::viewport/canvas-ready? vk)]
    (react/use-effect (fn []
                        (when (and object ready?)
                          (flow/dispatch ::viewport/check-to-zoom-to-object vk))
                        nil)
                      #js [object])
    nil))

(defn- on-scroll
  "The board never scrolls itself: when the page scrolls it (focusing a text
  field can), the scroll is turned into a pan. Original: y6h."
  [vk ^js e]
  (let [el (.-currentTarget e)
        x (.-scrollLeft el)
        y (.-scrollTop el)]
    (set! (.-scrollTop el) 0)
    (set! (.-scrollLeft el) 0)
    (when (or (pos? x) (pos? y))
      (let [zoom (flow/sub @flow/app-db ::viewport/zoom vk)]
        (flow/dispatch ::viewport/update-offset vk {:x (* x zoom) :y (* y zoom)})))))

(defn- board-view
  "Original: U7h."
  [{:keys [file-id pane-id] :as vk}]
  (r/with-let [_ (do
                   (flow/dispatch ::mode/select-default-tool-for-mode vk)
                   (flow/dispatch ::history/exit-history-mode pane-id)
                   (flow/dispatch ::focus-selected-item vk)
                   (flow/dispatch ::templates/show-sidebar-if-necessary vk)
                   (flow/dispatch ::default-style/copy-default-style-to-woc vk))]
    [react/provider {:context viewport-views/viewport-key-context :value vk}
     [:div {:class (cx (css :display :flex :height "100%" :width "100%") (css :flex-direction :column))}
      [content/surface (cond-> {:on-scroll #(on-scroll vk %)}
                         ;; The stack panel and the comments panel take room from the viewport.
                         (or (<sub ::stack-panel/panel) (<sub ::comments/panel-open? file-id)) (assoc :style {:padding-right 360}))
       [viewport-views/viewport vk]
       [scrollbar-views/scrollbars vk]
       ;; W1h is the scrollbars above. k6h watches the task containers the board's cards refer to
       ;; (task.state.index/referenced-task-container-ids), asking the server for items it has not
       ;; sent yet; the app holds every item of the workspace (locally, the whole library), so there
       ;; is nothing to fetch. It also holds the comments panel.
       [stack-views/panel vk]
       [comment-sidebar/panel vk]
       [backlinks/panel file-id {:position :absolute :left 16 :bottom 72 :width 360 :max-height "45%" :overflow-y :auto
                                 :margin 0 :padding "12px" :z-index 30 :border-radius "8px" :background "oklch(0.98 0.0025 248)"
                                 :box-shadow "0 6px 24px rgba(0,0,0,.2)"}]]
      ;; q7h is the sandbox's "Start exploring your ideas" template promotion: it shows only in the
      ;; hosted service's anonymous sandbox (Uyg), which this app doesn't have.
      ]]))

(defn- board-in-pane
  "Original: b8h."
  [vk]
  (r/with-let [;; :rebind-sub rebinds the modes' shortcuts when write access changes
               ;; (app.keyboard.views/mode-bindings).
               modes (into {} (for [m [:kb-mode/board :kb-mode/mindmap :kb-mode/flowchart :kb-mode/note
                                       :kb-mode/simple-note :kb-mode/task :kb-mode/sequence-diagram]]
                                [m {:viewport-key vk :rebind-sub [:items.state.access/can-write-content? (:file-id vk)]}]))
               _ (flow/dispatch ::keyboard/enter-mode modes)]
    [:<> [:f> zoom-to-initial-object vk] [board-view vk]]
    (finally (flow/dispatch ::keyboard/leave-mode modes))))

(defn- board-content
  "Original: c8h."
  [item]
  (let [pane (:pane (react/use-context pane-views/pane-context))
        vk (if pane
             (<sub ::viewport/viewport-key-for-pane-id (:pane-id pane))
             (viewport/backup-viewport-key (:item-id item)))]
    [board-in-pane vk]))

(defmethod content/content* :board [item _opts] [:f> board-content item])

(defn- text-commands
  "The text formatting commands (bold, italic, strikethrough, code,
  highlight, …) for the selected objects, or for the object being edited,
  which read each one's editor context. Original: k7h.
  Only the editor contexts are subscribed here; the commands themselves are
  board.views.cmd/text-commands."
  [vk]
  (let [ids (<sub :board.selection.state/selected-object-ids vk)
        single (when (= 1 (count ids)) (first ids))]
    (if (and single (<sub :board.input.state/is-input-object-id? single vk))
      (<sub :board.editor.state/editor-context single vk)
      (doseq [id ids] (<sub :board.editor.state/editor-context id vk)))
    nil))

(defn- present-commands
  "Original: K7h."
  [vk]
  (let [can-present? (<sub :board.present.state/can-present? vk)
        open? (<sub :board.present.primary.state/sidebar-open?)]
    [:<>
     [registry/command {:id :board-present :title "Start presenting" :category :view :icon :present-3-20
                        :disabled? (not can-present?)
                        :on-invoke-event [:board.present.state/start-presenting vk nil]}]
     [registry/command {:id :board-present-outline :title (if open? "Hide present panel" "Show present panel")
                        :category :view :icon :present-3-20
                        :on-invoke-event (if open?
                                           [:board.present.primary.state/close-sidebar]
                                           [:board.present.primary.state/open-sidebar])}]]))

(defn- comment-commands
  "The comments panel, the comments on the board, the resolved comments and
  the notifications for all comments. Original: G7h (the last two only with
  comment access)."
  [vk]
  (let [file-id (:file-id vk)
        panel? (<sub :board.comment.state/panel-open? file-id)
        hidden? (<sub :board.comment.state/badges-hidden? file-id)
        can-comment? (<sub :items.state.access/can-comment? file-id)
        resolved? (<sub :board.comment.state/show-resolved? file-id)
        following? (<sub :board.comment.state/following? file-id)]
    [:<>
     [registry/command {:id :file-comments :title (if panel? "Hide comments panel" "Show comments panel")
                        :category :view :icon :comment-outline-20
                        :on-invoke-event [:board.comment.state/toggle-panel file-id]}]
     [registry/command {:id :board-comments-on-board :title (if hidden? "Show comments on board" "Hide comments on board")
                        :category :view :icon :comment-outline-20 :shortcut "shift-alt-c"
                        :on-invoke-event [:board.comment.state/toggle-badges file-id :show-snackbar? true]}]
     [registry/command {:id :file-comments-resolved :title (if resolved? "Hide resolved comments" "Show resolved comments")
                        :category :view :icon :comment-resolve-20 :hidden? (not can-comment?)
                        :on-invoke-event [:board.comment.state/set-show-resolved file-id (not resolved?)]}]
     [registry/command {:id :file-comments-notifications
                        :title (if following? "Disable comment notifications" "Enable comment notifications")
                        :category :view :hidden? (not can-comment?)
                        :on-invoke-event [:board.comment.state/set-following file-id (not following?)]}]]))

(defn- debug-commands
  "Show or hide the canvas stats, a staff command (the debug feature). Original: N7h.
  The setting gates the stats d1h sends to the service's analytics, which this app
  has none of; N7h's table commands (all or translucent cell overlays, shown with
  the debug feature or the shift token) toggle the DOM overlay of each table cell,
  and the tables here keep one editor on the active cell, so there are none to show."
  []
  (let [debug? (<sub :debug.sidebar.state/debug?)
        show? (<sub :board.canvas.state/show-stats?)]
    [registry/command {:id :board-canvas-stats :title (if show? "Hide canvas stats" "Show canvas stats")
                       :category :debug :icon :stats-20 :disabled? (not debug?)
                       :on-invoke-event [:board.canvas.state/set-show-stats (not show?)]}]))

(defn- commands
  "A board's commands. Original: S7h."
  [item]
  (let [pane (:pane (react/use-context pane-views/pane-context))
        vk (when pane (<sub ::viewport/viewport-key-for-pane-id (:pane-id pane)))]
    (when vk
      [:<> [text-commands vk] [board-cmd/board-commands item vk] [present-commands vk] [comment-commands vk]
       [debug-commands]])))

(defmethod cmd/file-commands* :board [item] [:f> commands item])

