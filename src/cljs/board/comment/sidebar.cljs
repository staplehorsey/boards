(ns board.comment.sidebar
  "The comments panel: the board's threads in a column on the right, opened
  from the board's commands (\"Show comments panel\"). Original:
  board.comment.views.sidebar (JZh the tab, FZh the list, EZh a thread's row,
  HZh the comment settings, tZh the empty state).
  The header says how many comments there are; the settings fold out three
  switches (comments on the board, resolved comments, notifications for all
  comments); a row has the author, when, the text of the first comment cut
  short, and how many replies and reactions it has; clicking it focuses the
  thread on the board, and the open thread's row is lit."
  (:require [account.avatar.state]
            [board.comment.state :as state]
            [common.ago :as ago]
            [common.avatar :as avatar]
            [common.icon :as icon]
            [common.shortcut :as shortcut]
            [local.sync-views :as sync-views]
            [reagent.core :as r]
            [uni.core :refer [cx]]
            [uni.flow :as flow :refer [<sub]]))

;; A panel's colors (not the elevated ones of the bars over the canvas).
(def ^:private fg "var(--us-fg-base-3a2db074)")
(def ^:private fg-subtle "var(--us-fg-subtle-ec02c4a4)")
(def ^:private panel-bg "var(--us-bg-panel-de7da6f4)")
(def ^:private hairline "var(--us-border-subtle-7ef9e9b5)")

(defn- switch
  "A toggle. Original: Efe (rZh the row with its label)."
  [{:keys [checked? on-change label shortcut]}]
  [:div {:class "us-095ad1d2 us-18c54492 us-53606eab" :style {:padding "6px 0" :gap 12}}
   [:div {:style {:display "flex" :align-items "center" :gap 8 :color fg :font-size 14}}
    label
    (when shortcut [:span {:style {:color fg-subtle}} [shortcut/shortcut shortcut]])]
   [:button {:type :button :role :switch :aria-label label :aria-checked (boolean checked?)
             :on-click #(on-change (not checked?))
             :class (cx "us-22e00d6b us-9d025e6c"
                        (if checked? "us-093c43a6 us-c45d9500 us-142dd59f us-089367ae" "us-97631ce6 us-089367ae"))}
    [:span {:aria-hidden true :class (cx "us-8cc3897d us-d1f477cf" (when checked? "us-add46f1e"))}]]])

(defn- settings
  "Original: HZh."
  [file-id]
  (r/with-let [open? (r/atom false)]
    [:div {:data-wc "comment-settings" :style {:border-top (str "1px solid " hairline) :flex "none"}}
     [:button {:type :button :aria-expanded @open? :on-click #(swap! open? not)
               :style {:display "flex" :align-items "center" :width "100%" :padding "10px 20px" :border 0 :cursor "pointer"
                       :background "transparent" :color fg :gap 8}}
      [icon/icon {:icon :settings-20}]
      [:div {:style {:flex 1 :text-align "left" :font-size 14 :font-weight 500}} "Comment settings"]
      [icon/icon {:icon (if @open? :chevron-up-16 :chevron-down-16)}]]
     (when @open?
       [:div {:style {:padding "0 20px 12px"}}
        [switch {:label "Show comments on the board" :shortcut "shift-alt-c"
                 :checked? (not (<sub :board.comment.state/badges-hidden? file-id))
                 :on-change (fn [_] (flow/dispatch :board.comment.state/toggle-badges file-id))}]
        [switch {:label "Show resolved comments"
                 :checked? (<sub ::state/show-resolved? file-id)
                 :on-change #(flow/dispatch ::state/set-show-resolved file-id %)}]
        [switch {:label "Receive notifications for all comments"
                 :checked? (<sub ::state/following? file-id)
                 :on-change #(flow/dispatch ::state/set-following file-id %)}]])]))

(defn- counts-text
  "\"2 replies, 1 reaction\". Original: vZh."
  [replies reactions]
  (let [r (when (pos? replies) (str replies (if (= 1 replies) " reply" " replies")))
        e (when (pos? reactions) (str reactions (if (= 1 reactions) " reaction" " reactions")))]
    (not-empty (clojure.string/join ", " (remove nil? [r e])))))

(defn- reactions-count [c]
  (reduce + (map count (vals (get-in c [:data :reactions :user-reactions])))))

(defn- focus!
  "Shows thread `root`: on a board its badge and box are brought into view; on
  a page its thread is scrolled to."
  [vk root]
  (if (:page? vk)
    (let [id (str (:item-id root))]
      (flow/dispatch ::state/open-thread (:item-id root))
      (js/setTimeout #(some-> (js/document.querySelector (str "[data-wc=discussion-thread][data-thread-id='" id "']"))
                              (.scrollIntoView #js {:block "center" :behavior "smooth"}))
                     50))
    (flow/dispatch ::state/focus-comment vk (:item-id root) :from-sidebar? true)))

(defn- thread-row
  "A thread of the list. Original: EZh."
  [vk root selected?]
  (let [user-id (get-in root [:data :user-id])
        av (<sub :account.avatar.state/service-avatar user-id)
        replies (<sub ::state/replies vk (:item-id root))
        text (state/content->text (get-in root [:data :content]))
        unread (<sub ::state/unread-count vk (:item-id root))
        resolved? (state/resolved? root)]
    [:div {:role "button" :tab-index 0 :data-wc "comment-sidebar-thread" :data-thread-id (str (:item-id root))
           :data-selected (boolean selected?)
           :on-click #(focus! vk root)
           :on-key-down (fn [^js e] (when (= "Enter" (.-key e)) (focus! vk root)))
           :style {:display "flex" :gap 12 :padding "12px 20px" :cursor "pointer" :color fg
                   :background-color (if selected? "var(--us-bg-menu-item-selected-bd5fea49)" "transparent")
                   :opacity (if resolved? 0.6 1)}}
     [avatar/avatar {:avatar (or av {:user-id user-id}) :size 32}]
     [:div {:style {:flex 1 :min-width 0}}
      [:div {:style {:display "flex" :gap 8 :align-items "baseline" :font-size 13}}
       [:span {:style {:font-weight 600 :overflow "hidden" :text-overflow "ellipsis" :white-space "nowrap"}}
        (or (not-empty (:name av)) "Local user")]
       [:span {:style {:color fg-subtle}} (ago/ago (get-in root [:data :published]))]
       (when resolved? [icon/icon {:icon :check-12 :width 12 :height 12}])
       (when (pos? unread)
         [:span {:data-wc "comment-sidebar-unread"
                 :style {:margin-left "auto" :min-width 16 :height 16 :border-radius 8 :padding "0 4px" :font-size 11 :font-weight 600
                         :display "flex" :align-items "center" :justify-content "center" :color "var(--us-fg-on-color-31249f46)"
                         :background-color "var(--us-bg-comment-accent-b48001f4, var(--us-bg-accent-purple-69d27e5d))"}}
          unread])]
      [:div {:style {:font-size 14 :line-height "20px" :margin-top 2 :overflow "hidden" :display "-webkit-box"
                     :-webkit-line-clamp 3 :-webkit-box-orient "vertical" :white-space "pre-wrap"}}
       text]
      (when-let [t (counts-text (count replies) (+ (reactions-count root) (reduce + (map reactions-count replies))))]
        [:div {:style {:font-size 12 :color fg-subtle :margin-top 4}} t])]]))

(defn panel
  "The panel of board `vk`. Original: the comments tab with its list (JZh, FZh)."
  [vk]
  (when (<sub ::state/panel-open? (:file-id vk))
    (let [file-id (:file-id vk)
          threads (<sub ::state/panel-threads file-id)
          open (<sub ::state/open)]
      [:div {:data-wc "comments-panel" :on-mouse-down #(.stopPropagation %)
             :style {:position "absolute" :top 0 :right 0 :bottom 0 :width 360 :z-index 20 :display "flex" :flex-direction "column"
                     :box-sizing "border-box" :background panel-bg :box-shadow (str "-1px 0 0 " hairline)}}
       [:div {:style {:display "flex" :align-items "center" :height 50 :padding "0 12px 0 20px" :flex "none" :gap 8}}
        [:div {:style {:flex 1 :font-size 16 :font-weight 600 :color fg :font-family "Dinsical, system-ui, sans-serif"}}
         (if (empty? threads) "Comments" (str (count threads) (if (= 1 (count threads)) " comment" " comments")))]
        [:button {:type "button" :aria-label "Close" :on-click #(flow/dispatch ::state/close-panel file-id)
                  :style {:display "flex" :border 0 :background "transparent" :cursor "pointer" :color fg-subtle :padding 4}}
         [icon/icon {:icon :close-20}]]]
       (if (empty? threads)
         [:div {:style {:flex 1 :display "flex" :align-items "center" :justify-content "center" :color fg-subtle :font-size 14}}
          "No comments yet"]
         [:div {:style {:flex 1 :overflow-y "auto"}}
          (for [root threads]
            ^{:key (:item-id root)} [thread-row vk root (= (:item-id root) (:thread-id open))])])
       ;; The local editions (not parity runs): others' comments need a server (local.sync-views).
       (when (sync-views/enabled?)
         [:button {:type "button" :data-wc "comments-server-prompt" :on-click #(sync-views/prompt! :comments file-id)
                   :style {:border 0 :background "transparent" :cursor "pointer" :color fg-subtle :font-size 13
                           :padding "8px 20px" :text-align "left"}}
          "Comments stay with this board. To discuss it with others, use a server…"])
       [settings file-id]])))
