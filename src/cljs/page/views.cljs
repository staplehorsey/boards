(ns page.views
  "A doc in a pane: the page-wide editor over the file's blocks, with the
  discussion prompt and the action bar below. Original: the :page file
  content (main.js n3 and the page action bar, 283909, 353628).
  The page has a discussion under its text (board.comment.discussion): the
  Start a discussion… button opens it, and its threads are listed in the
  comments panel that the titlebar's Comments button opens.
  TODO(port): the page's ~40 plugins (tables, embeds, callouts, toggles,
  the outline, zen mode, history), the text size and layout menu and focus
  mode buttons (they do nothing yet), and templates."
  (:require [app.pane.views :as pane-views]
            [board.actionbar.views :as actionbar]
            [board.comment.discussion :as discussion]
            [board.comment.sidebar :as comment-sidebar]
            [board.comment.state :as comments]
            [items.state.access]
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
  "Original: Smj, the \"Start a discussion…\" button under the page; it opens
  the discussion with a thread being written."
  [item-id]
  [:button {:type "button" :data-wc "page-discussion-prompt" :on-click #(flow/dispatch ::comments/open-discussion item-id)
            :style {:position :absolute :left "calc(50% - 368px)" :bottom "20px" :height "36px"
                    :padding "0 10px" :border 0 :background :none :cursor :pointer
                    :color "oklch(62% 0.03 248)" :font-family "Dinsical,system-ui,sans-serif" :font-size "15px"}}
   "Start a discussion\u2026"])

(defn- page-discussion
  "The threads under the page's text, once there is one or the prompt was
  clicked. Original: Umj (Tmj the box to start a thread, v2h the threads)."
  [vk item-id]
  (let [threads (<sub ::comments/threads-of item-id item-id)]
    (when (or (seq threads) (<sub ::comments/discussion-open? item-id))
      [:div {:data-wc "page-discussion" :style {:width 736 :max-width "100%" :margin "0 auto" :padding "20px 0 80px" :box-sizing "border-box"}}
       [discussion/threads vk item-id {:composing? (empty? threads)}]])))

(defn- page-content [item]
  (let [pane (:pane (react/use-context pane-views/pane-context))
        item-id (:item-id item)
        vk {:file-id item-id :page? true :pane-id (:pane-id pane)}
        item (<sub ::items/item item-id)
        can-comment? (<sub :items.state.access/can-comment? item-id)
        discussion? (or (seq (<sub ::comments/threads-of item-id item-id)) (<sub ::comments/discussion-open? item-id))]
    [content/surface
     [:div {:style {:flex 1 :overflow-y :auto :scrollbar-gutter :stable :position :relative :background-color "oklch(0.98 0.0025 248)"} :data-wc "page-viewport"}
      ;; With a discussion the text is as tall as it is, so the discussion follows it
      ;; (the editor otherwise fills the page, to take a click anywhere).
      (if discussion?
        [:div {:data-wc "page-text"} [editor/page-editor vk item]]
        [editor/page-editor vk item])
      [page-discussion vk item-id]]
     (when (and can-comment? (not discussion?)) [discussion-prompt item-id])
     [comment-sidebar/panel vk]
     [page-bar vk item-id]]))

(defmethod content/content* :page [item _opts] [:f> page-content item])

(defmethod file-titlebar/file-type-actions* :page [{:keys [item]}]
  ;; The comments button opens the panel of the page's threads. Original: the
  ;; page's titlebar actions (JZh).
  (let [item-id (:item-id item)]
    [titlebar/group-button {:aria {:label "Comments"} :tooltip "Comments" :selected? (<sub ::comments/panel-open? item-id)
                            :on-click #(flow/dispatch ::comments/toggle-panel item-id)}
     [icon {:icon :comment-outline-20}]]))
