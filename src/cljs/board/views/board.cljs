(ns board.views.board
  "A board in a pane: resolves its viewport key, then renders the viewport
  and board chrome. Original: c8h/b8h/V7h/U7h (main.js:345121-345160)."
  (:require [app.pane.views :as pane-views]
            [board.object.state]
            [board.viewport.state :as viewport]
            [board.viewport.views :as viewport-views]
            [file.views.content :as content]
            [reagent.core :as r]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :refer [<sub]]))

(defn- zoom-to-initial-object
  "Zooms to the object a link pointed at once the canvas is ready. Original: V7h."
  [vk]
  (let [object (<sub :board.object.state/initial-zoom-object (:file-id vk))
        ready? (<sub ::viewport/canvas-ready? vk)]
    (react/use-effect (fn []
                        (when (and object ready?)
                          ;; TODO(port): :board.viewport.state/check-to-zoom-to-object.
                          nil))
                      #js [object])
    nil))

(defn- board-view
  "Original: U7h."
  [{:keys [file-id pane-id] :as vk}]
  (r/with-let [_ (do
                   ;; TODO(port): the mount-time events of the original:
                   ;; :board.toolbar.mode.state/select-default-tool-for-mode,
                   ;; :board.history.state/exit-history-mode (pane-id),
                   ;; :board.views.board/focus-selected-item,
                   ;; :board.sidebar.templates.state/show-sidebar-if-necessary,
                   ;; :board.object.state.default-style/copy-default-style-to-woc.
                   pane-id)]
    [react/provider {:context viewport-views/viewport-key-context :value vk}
     [:div {:class (cx (css :display :flex :height "100%" :width "100%") (css :flex-direction :column))}
      ;; TODO(port): on-scroll (y6h) keeps the viewport in place when the page scrolls.
      [content/surface {}
       [viewport-views/viewport vk]
       ;; TODO(port): W1h (board overlays) and k6h (sidebar) for file-id.
       (do file-id nil)]
      ;; TODO(port): q7h.
      ]]))

(defn- board-in-pane
  "Original: b8h."
  [vk]
  ;; TODO(port): enters the board keyboard modes (:app.keyboard.state/enter-mode,
  ;; :kb-mode/board …) while mounted.
  [:<> [:f> zoom-to-initial-object vk] [board-view vk]])

(defn- board-content
  "Original: c8h."
  [item]
  (let [pane (:pane (react/use-context pane-views/pane-context))
        vk (if pane
             (<sub ::viewport/viewport-key-for-pane-id (:pane-id pane))
             (viewport/backup-viewport-key (:item-id item)))]
    [board-in-pane vk]))

(defmethod content/content* :board [item _opts] [:f> board-content item])

