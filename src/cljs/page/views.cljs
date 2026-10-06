(ns page.views
  "A doc in a pane: the page-wide editor over the file's blocks, with the
  discussion prompt and the action bar below. Original: the :page file
  content (main.js n3 and the page action bar, 283909, 353628).
  TODO(port): the page's ~40 plugins (tables, embeds, callouts, toggles,
  the outline, zen mode, history, comments), the text size and layout menu
  and focus mode buttons (they do nothing yet), and templates."
  (:require [app.pane.views :as pane-views]
            [board.actionbar.views :as actionbar]
            [board.editor.views :as editor]
            [editor.selection.plugin.contextbar.formatting.views]
            [editor.core.state.undo]
            [common.icon :refer [icon]]
            [file.titlebar.views :as file-titlebar]
            [file.views.content :as content]
            [items.views.titlebar :as titlebar]
            [items.state :as items]
            [red.react :as react]
            [uni.flow :as flow :refer [<sub]]))

(defn- page-bar
  "The action bar at the bottom right of a doc. Original: the page action
  bar (Qme with the undo/redo, focus mode, history, text size, command menu
  and help groups)."
  [vk item-id]
  [:f> actionbar/action-bar {:viewport-key vk}
   [actionbar/group
    [actionbar/action-button {:tooltip "Undo" :shortcut "defmod-z" :sprite-icon :undo-20 :left? true
                              :disabled? (not (<sub :editor.core.state.undo/undoable? item-id))
                              :on-click #(flow/dispatch :editor.core.state.undo/undo vk item-id)}]
    [actionbar/action-button {:tooltip "Redo" :shortcut "shift-defmod-z" :sprite-icon :redo-20 :right? true
                              :disabled? (not (<sub :editor.core.state.undo/redoable? item-id))
                              :on-click #(flow/dispatch :editor.core.state.undo/redo vk item-id)}]]
   [actionbar/group
    [actionbar/action-button {:tooltip "Focus mode" :sprite-icon :actionbar-focus-mode-20 :left? true :right? true
                              :on-click (fn [] nil)}]]
   [actionbar/group
    [actionbar/action-button {:tooltip "Time machine" :sprite-icon :history-20 :left? true :right? true
                              :on-click (fn [] nil)}]]
   [actionbar/group
    [actionbar/action-button {:tooltip "Text size and layout" :sprite-icon :font-20 :left? true :right? true
                              :on-click (fn [] nil)}]]
   [actionbar/help]])

(defn- discussion-prompt
  "Original: the \"Start a discussion…\" button under the page."
  []
  [:button {:type "button"
            :style {:position :absolute :left "calc(50% - 368px)" :bottom "20px" :height "36px"
                    :padding "0 10px" :border 0 :background :none :cursor :pointer
                    :color "oklch(62% 0.03 248)" :font-family "Dinsical,system-ui,sans-serif" :font-size "15px"}}
   "Start a discussion\u2026"])

(defn- page-content [item]
  (let [pane (:pane (react/use-context pane-views/pane-context))
        item-id (:item-id item)
        vk {:file-id item-id :page? true :pane-id (:pane-id pane)}
        item (<sub ::items/item item-id)]
    [content/surface
     [:div {:style {:flex 1 :overflow-y :auto :scrollbar-gutter :stable :position :relative :background-color "oklch(0.98 0.0025 248)"} :data-wc "page-viewport"}
      [editor/page-editor vk item]]
     [discussion-prompt]
     [page-bar vk item-id]]))

(defmethod content/content* :page [item _opts] [:f> page-content item])

(defmethod file-titlebar/file-type-actions* :page [_]
  ;; The comments button. Original: the page's titlebar actions.
  ;; TODO(port): comments.
  [titlebar/group-button {:aria {:label "Comments"} :tooltip "Comments" :on-click (fn [] nil)}
   [icon {:icon :comment-outline-20}]])
