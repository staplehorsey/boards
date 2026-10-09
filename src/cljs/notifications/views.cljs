(ns notifications.views
  "The inbox: the list of notifications beside the open item, its header with
  the actions menu, a row for each notification and the empty states of the
  main area. Original: notifications.views (Wmi the header, Vmi its actions,
  Rmi the list, Emi/Bmj the rows, tIi the empty states of the main area).
  A row shows who did what (\"Ann mentioned you\", \"replied\", \"commented\",
  \"assigned you\"), the file or task it is on, when, and the words; hovering
  it offers Mark as unread (once read) and Delete notification, and an unread
  one has a dot. Opening one marks it read and goes to what it names."
  (:require [account.avatar.state]
            [app.api]
            [app.root.state]
            [common.ago :as ago]
            [common.avatar :as avatar]
            [common.icon :as icon]
            [common.menu :as menu]
            [notifications.state :as state]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private fg "var(--us-fg-base-elevated-88b39708)")
(def ^:private fg-subtle "var(--us-fg-subtle-elevated-6097c6e0)")
(def ^:private bg-hover "var(--us-bg-navbar-hover-af98fb47)")
(def ^:private bg-selected "var(--us-bg-navbar-selected-e1736c64)")
(def ^:private bg-bar "var(--us-bg-navbar-71c9c3a8)")
(def ^:private bg-canvas "var(--us-bg-canvas-fb2bc175)")

(defn- actor-text
  "What the notification says happened. Original: Amj."
  [{:keys [notification-reason actors]}]
  (let [names (keep #(not-empty (:name %)) actors)
        who (case (count names) 0 "Someone" 1 (first names) (str (first names) " and " (dec (count names)) " more"))]
    (str who " " (case notification-reason
                   "mention" "mentioned you"
                   "reply" "replied"
                   "assignment" "assigned you"
                   "commented"))))

(defn- icon-button
  "A small icon button: a row's action, the header's menu. Original: rmi."
  [{:keys [icon label on-click aria-haspopup]}]
  (r/with-let [hover? (r/atom false)]
    [:button {:type "button" :aria-label label :title label :aria-haspopup aria-haspopup
              :on-mouse-enter #(reset! hover? true) :on-mouse-leave #(reset! hover? false)
              :style {:display "flex" :align-items "center" :justify-content "center" :width 28 :height 28
                      :border "0" :border-radius 4 :cursor "pointer" :padding 0
                      :background-color (if @hover? bg-hover "transparent")
                      :color (if @hover? fg fg-subtle)}
              :on-click (fn [^js e] (.stopPropagation e) (.preventDefault e) (on-click))}
     [icon/icon {:icon icon :width 20 :height 20}]]))

(defn- notification-row
  "Original: Emi (the row) with Bmj (its avatar and words)."
  [{:keys [notification-id read created title board-title excerpt actors removed] :as n} selected?]
  (r/with-let [hover? (r/atom false)]
    (let [actor (first actors)
          av (or (<sub :account.avatar.state/service-avatar (:user-id actor)) {:name (:name actor)})]
      [:div {:class "notification-row-container" :style {:position "relative"}}
       [:div {:class (str "notification-list-item" (when selected? " notification-list-item-selected"))
              :role "link" :tab-index 0 :data-wc "notification-list-item" :data-notification-id (str notification-id)
              :data-read (boolean read)
              :style {:position "relative" :display "flex" :align-items "flex-start" :gap 10 :padding "10px 12px 10px 20px"
                      :cursor "pointer" :color fg
                      :background-color (cond selected? bg-selected @hover? bg-hover :else "transparent")}
              :on-mouse-enter #(reset! hover? true) :on-mouse-leave #(reset! hover? false)
              :on-click #(flow/dispatch ::state/open-notification notification-id)
              :on-key-down (fn [^js e] (when (= "Enter" (.-key e)) (flow/dispatch ::state/open-notification notification-id)))}
        (when-not read
          [:span {:data-wc "notification-unread" :aria-label "Unread"
                  :style {:position "absolute" :left 7 :top 22 :width 8 :height 8 :border-radius "50%"
                          :background-color "var(--us-bg-accent-blue-75289670)"}}])
        [avatar/avatar {:avatar (assoc av :user-id (:user-id actor)) :size 32}]
        [:div {:style {:flex 1 :min-width 0 :display "flex" :flex-direction "column" :gap 2}}
         [:div {:style {:display "flex" :justify-content "space-between" :gap 8 :font-size 13 :color fg-subtle}}
          [:span {:style {:overflow "hidden" :text-overflow "ellipsis" :white-space "nowrap"}}
           (if removed "Private or removed file" (or (not-empty title) (not-empty board-title) "Untitled"))]
          [:span {:style {:flex-shrink 0}} (ago/ago created)]]
         [:div {:style {:font-size 14 :font-weight (if read 400 600)}} (actor-text n)]
         (when (seq excerpt)
           [:div {:style {:font-size 13 :color fg-subtle :overflow "hidden" :text-overflow "ellipsis" :white-space "nowrap"}}
            excerpt])]
        (when @hover?
          [:div {:style {:display "flex" :gap 2 :flex-shrink 0}}
           (when read
             [icon-button {:icon :inbox-20 :label "Mark as unread"
                           :on-click #(flow/dispatch ::state/set-read [notification-id] false)}])
           [icon-button {:icon :delete-outline-20 :label "Delete notification"
                         :on-click #(flow/dispatch ::state/delete notification-id)}]])]])))

(defn- actions-menu
  "Mark all as read, Delete all notifications. Original: Tmi."
  [{:keys [on-close]}]
  (let [total (<sub ::state/total-count)
        unread (<sub ::state/unread-count)]
    [:<>
     [:div {:style {:position "fixed" :inset 0 :z-index 40} :on-mouse-down on-close}]
     [:div {:role "menu" :data-wc "notifications-actions"
            :class "us-b714648c us-3a729614 us-ff34a5d8 us-601513f5 us-d5509e48 us-386e09a7 us-c54f19f1"
            :style {:position "absolute" :right 8 :top 44 :z-index 50 :min-width 240
                    "--shortcut-bg-color" "var(--us-bg-shortcut-elevated-d8f0b109)"
                    "--shortcut-color" "var(--us-fg-base-elevated-88b39708)"}}
      [menu/menu-item {:icon :check-20 :title "Mark all as read" :disabled? (zero? unread)
                       :container* :button :container-props {:type :button :role "menuitem"}
                       :on-click (fn [] (on-close) (flow/dispatch ::state/mark-all-read))}]
      [menu/menu-item {:icon :delete-outline-20 :title "Delete all notifications" :danger? true :disabled? (zero? total)
                       :container* :button :container-props {:type :button :role "menuitem"}
                       :on-click (fn [] (on-close) (flow/dispatch ::state/delete-all))}]]]))

(defn- header
  "Original: Wmi."
  []
  (r/with-let [open? (r/atom false)]
    [:div {:style {:position "relative" :display "flex" :align-items "center" :justify-content "space-between"
                   :padding "12px 12px 8px 20px" :flex-shrink 0}}
     [:div {:style {:font-size 18 :font-weight 600 :color fg}} "Inbox"]
     [icon-button {:icon :more-20 :label "More actions" :aria-haspopup "menu" :on-click #(swap! open? not)}]
     (when @open? [actions-menu {:on-close #(reset! open? false)}])]))

(defn- list-body
  "Original: Rmi (the virtual list; a page at a time reads the next)."
  []
  (let [notifications (<sub ::state/notifications)
        selected (<sub ::state/selected-notification-id)]
    (if (empty? notifications)
      [:div {:style {:padding "24px 20px" :color fg-subtle :font-size 14} :data-wc "notifications-empty"}
       (if (<sub ::state/loaded?) "No notifications yet" "")]
      [:div {:style {:flex 1 :overflow-y "auto"} :data-wc "notification-list"
             :on-scroll (fn [^js e]
                          (let [el (.-target e)]
                            (when (< (- (.-scrollHeight el) (.-scrollTop el) (.-clientHeight el)) 200)
                              (flow/dispatch ::state/fetch-more))))}
       (doall (for [n notifications]
                ^{:key (str (:notification-id n))}
                [notification-row n (= selected (:notification-id n))]))])))

(defn inbox-bar
  "The inbox beside the open item. Original: xIi (Wmi over the list)."
  []
  [:div {:data-wc "inbox"
         :style {:display "flex" :flex-direction "column" :flex-shrink 0 :height "100%" :overflow "hidden"
                 :width (<sub ::state/notifications-bar-width)
                 :background-color bg-bar :border-right "1px solid var(--us-border-subtle-elevated-93bac843)"}}
   [header]
   [list-body]])

(defn empty-view
  "What the main area says while no notification is open. Original: tIi."
  []
  (let [total (<sub ::state/total-count)
        unread (<sub ::state/unread-count)]
    [:div {:data-wc "inbox-empty"
           :style {:position "absolute" :inset 0 :z-index 5 :display "flex" :flex-direction "column" :align-items "center"
                   :justify-content "center" :gap 8 :background-color bg-canvas :color "var(--us-fg-subtle-ec02c4a4)"}}
     [icon/icon {:icon :inbox-20 :width 48 :height 48}]
     [:div {:style {:font-size 16}}
      (if (zero? total)
        "Notifications will appear to the left"
        (str "You have " unread " unread " (if (= 1 unread) "notification" "notifications")))]]))

(defn inbox-layout
  "The inbox and, beside it, `content` (the panes)."
  [content]
  [:div {:style {:display "flex" :flex 1 :min-height 0}}
   [inbox-bar]
   [:div {:style {:flex 1 :position "relative" :min-width 0 :display "flex"}}
    content
    (when-not (<sub ::state/selected-notification-id) [empty-view])]])
