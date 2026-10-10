(ns page.views
  "A doc in a pane: the page-wide editor over the file's blocks, with the
  outline at its left edge, the discussion under its text, the \"Start a
  discussion…\" prompt and the action bar below. Original: the :page file
  content (main.js n3 and the page action bar, 283909, 353628; the view VMi,
  353995).
  The page's plugins that the editor draws itself (tables, embeds, callouts,
  toggles) are those of editor.slash.state and board.editor.views."
  (:require [app.pane.views :as pane-views]
            [board.actionbar.views :as actionbar]
            [board.comment.state]
            [board.contextbar.views.controls :as c]
            [board.editor.views :as editor]
            [board.history.state :as history]
            [common.backlinks.views :as backlinks]
            [common.icon :refer [icon]]
            [common.menu :as menu]
            [editor.blockument.comment.state :as comment-state]
            [editor.selection.plugin.contextbar.formatting.views]
            [editor.core.state.undo]
            [file.titlebar.views :as file-titlebar]
            [file.views.content :as content]
            [items.state :as items]
            [items.url]
            [items.state.access]
            [page.comments.views :as page-comments]
            [page.history.state :as page-history]
            [page.outline.views :as outline]
            [page.state :as page-state]
            [page.table.views]
            [page.text-options.state :as text-options]
            [page.zen-mode.state :as zen]
            [page.zen-mode.views :as zen-views]
            [red.keyboard.views :as kb]
            [red.react :as react]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn- text-size-menu
  "The button that opens the doc's text size and layout: the width of the
  column and the size of the text. Original: mMi (with iMi and hMi)."
  []
  (r/with-let [open? (r/atom false)]
    (let [scale (<sub ::text-options/font-scale)
          width (<sub ::text-options/text-width)
          item (fn [title selected? event]
                 ^{:key title}
                 [menu/menu-item (cond-> {:title [title] :on-click #(apply flow/dispatch event)}
                                   selected? (assoc :icon :check-2-20))])
          arrow (fn [d class]
                  [:svg {:width 14 :height 14 :view-box "0 0 14 14" :class class}
                   [:path {:d d :fill "currentColor" :stroke "currentColor" :stroke-linejoin "round"}]])]
      [:div {:class "us-4bff2973 us-4cda0f7c"}
       [actionbar/action-button {:tooltip (when-not @open? "Text size and layout") :sprite-icon :font-20 :left? true :right? true
                                 :active? @open? :tracking-name :text-options
                                 :on-click #(c/toggle-on-click % open? :hide-on-escape? true)}]
       (when @open?
         [c/popover {:class "us-366ec544 us-63afd5f5 us-e8150d53 contextbar-theme-dark"}
          [:div {:class "us-5fdb58e1 us-b7c14dac us-845d93e7 us-095ad1d2 us-18c54492 us-48e9448f us-90abe121 us-1428c369 us-70256366 us-5693fab4 us-886c9cf8 us-55dfc0f6 us-f24079df"}
           [arrow "M10.5 5.5H3.5L7 9.5L10.5 5.5Z" "us-d8a316bb us-e1f68ad3 us-3a7d77d5"]
           [c/keys-label [c/mod-key "-"]]
           [arrow "M10.5 9.5H3.5L7 5.5L10.5 9.5Z" "us-d8a316bb us-e343964b us-ae00d487 us-3a7d77d5"]
           [c/keys-label [c/mod-key "="] :class "us-e343964b"]]
          (item "Narrow" (= :narrow width) [::text-options/set-text-width :narrow])
          (item "Wide" (= :wide width) [::text-options/set-text-width :wide])
          [menu/menu-separator]
          (item "Large" (= :l scale) [::text-options/set-font-scale :l])
          (item "Medium" (= :m scale) [::text-options/set-font-scale :m])
          (item "Small" (= :s scale) [::text-options/set-font-scale :s])])])))

(defn- page-bar
  "The action bar at the bottom right of a doc. Original: the page action
  bar (Qme with the undo/redo, focus mode, history, text size, command menu
  and help groups); in history mode the timeline takes the place of the
  first three groups (uMi)."
  [vk item-id]
  (let [pane-id (:pane-id vk)
        history? (<sub ::history/history-mode? pane-id)
        can-write? (<sub :items.state.access/can-write-content? item-id)]
    [:f> actionbar/action-bar {:viewport-key vk}
     [kb/bindings {"defmod-=" #(do (flow/dispatch ::text-options/scale-up) true)
                   "defmod--" #(do (flow/dispatch ::text-options/scale-down) true)}]
     (if history?
       [actionbar/history-panel (assoc vk :restore-event ::page-history/restore-snapshot
                                       :fork-event ::page-history/fork-snapshot :noun "doc" :hide-current-state? true)]
       [:<>
        (when can-write?
          [actionbar/group
           [actionbar/action-button {:tooltip "Undo" :shortcut "defmod-z" :sprite-icon :undo-20 :left? true
                                     :disabled? (not (<sub :editor.core.state.undo/undoable? item-id))
                                     :on-click #(flow/dispatch :editor.core.state.undo/undo vk item-id)}]
           [actionbar/action-button {:tooltip "Redo" :shortcut "shift-defmod-z" :sprite-icon :redo-20 :right? true
                                     :disabled? (not (<sub :editor.core.state.undo/redoable? item-id))
                                     :on-click #(flow/dispatch :editor.core.state.undo/redo vk item-id)}]])
        (when can-write?
          [actionbar/group
           [actionbar/action-button {:tooltip "Focus mode" :sprite-icon :actionbar-focus-mode-20 :left? true :right? true
                                     :tracking-name :focus-mode
                                     :on-click #(flow/dispatch ::zen/set-zen-mode item-id true)}]])
        (when can-write?
          [actionbar/group
           [actionbar/action-button {:tooltip "Version history" :sprite-icon :history-20 :left? true :right? true
                                     :on-click #(flow/dispatch ::history/enter-history-mode pane-id)}]])])
     [actionbar/group [text-size-menu]]
     [actionbar/help]]))

(defn- discussion-prompt
  "Original: the \"Start a discussion…\" button under the page."
  [item-id]
  [:button {:type "button" :on-click #(flow/dispatch ::comment-state/start-discussion item-id)
            :style {:position :absolute :left "calc(50% - 368px)" :bottom "20px" :height "36px"
                    :padding "0 10px" :border 0 :background :none :cursor :pointer
                    :color "var(--us-fg-subtler-5522f09d)" :font-family "Dinsical,system-ui,sans-serif" :font-size "15px"}}
   "Start a discussion…"])

(defn- history-view
  "The doc as the selected change of its history left it, with what the
  change altered marked; before any is selected, the doc as it is."
  [pane-id item]
  (let [snapshot (<sub ::page-history/snapshot pane-id)
        changed (<sub ::page-history/changed-block-ids pane-id)]
    [editor/page-snapshot (or snapshot item) changed]))

(defn- page-content [item]
  (let [pane (:pane (react/use-context pane-views/pane-context))
        item-id (:item-id item)
        pane-id (:pane-id pane)
        vk {:file-id item-id :page? true :pane-id pane-id}
        item (<sub ::page-state/doc item-id)
        zen? (<sub ::zen/zen-mode? item-id)
        history? (<sub ::history/history-mode? pane-id)
        discussion? (or (seq (<sub ::comment-state/discussion-threads item-id))
                        (<sub ::comment-state/discussion-composing? item-id))
        anchor (<sub :items.url/anchor-block-id)]
    ;; A link to a block of the doc (its @anchor) scrolls to the block.
    (react/use-effect
     (fn []
       (if anchor
         (let [t (js/setTimeout
                  (fn []
                    (when-let [el (js/document.querySelector (str "[data-wc=page-viewport] [data-block-id=\"" anchor "\"]"))]
                      (.scrollIntoView el #js {:block "center"})
                      (flow/dispatch :items.url/clear-anchor-block-id)))
                  150)]
           #(js/clearTimeout t))
         js/undefined))
     #js [(str anchor) (str item-id)])
    ;; The original's chain: the page surface > the full-screen element > the viewport > two
    ;; layout boxes > the editor.
    [content/surface {:class "us-44a0e978" :style {:background-color "var(--us-bg-page-b93984ee)"}}
     [:div {:class "us-687a0a88 us-4bff2973" :id (zen/zen-element-id item-id)}
      [:div {:class (str "viewport" pane-id " us-c5e76ab1 us-095ad1d2 us-4c8942f4 us-e52094c5 us-1f455b90 us-0e160099 us-7dd10d07 us-29a0b051 us-4286499f us-a7b331c0 us-2c0f3c06")
             ;; (Placed by its classes, absolute at the top left, as tall as the full-screen element:
             ;; the original measures its height into the style.)
             :style {:height "100%" :overflow-y :auto :scrollbar-gutter :stable :background-color "var(--us-bg-page-b93984ee)"}
             :data-wc "page-viewport"}
       [:div {:class "us-095ad1d2 us-24ea800e us-4c8942f4"}
        [:div {:class "us-687a0a88 us-969368ba"}
         (if history?
           [history-view pane-id item]
           [editor/page-editor vk item (when-not zen? [:<>
                                                       [page-comments/discussion vk item-id]
                                                       [backlinks/panel item-id nil]])])]]
       (when-not history? [page-comments/gutter vk item-id])]
      (when-not (or zen? history?) [outline/outline item-id])
      (when-not (or zen? history? discussion?) [discussion-prompt item-id])
      (cond
        zen? [zen-views/zen-ui item-id]
        :else [page-bar vk item-id])]]))

(defmethod content/content* :page [item _opts] [:f> page-content item])

(defmethod file-titlebar/file-type-actions* :page [_]
  ;; The comments button and its menu. Original: the page's titlebar actions.
  [page-comments/comments-menu])
