(ns notifications.views
  "The inbox: the list of notifications beside the open item, its header with
  the actions menu, a row for each notification and the empty states of the
  main area. Original: notifications.views (Wmi the header, Vmi/Tmi its
  actions, ini the panel, Rmi the list, Emi/Bmi/Bmj/rni the rows, wmi their
  hover actions, eni/tIi/sIi/pIi the empty states, and the :inbox root view
  that lays them out: the header in the titlebar row, the panel and the main
  area side by side below it; main.js:352610-353030, 363970-364030, 514224).
  A row shows who did what (\"Ann mentioned you\", \"replied\", \"commented\",
  \"assigned you\"), the file or task it is on, when, and the words; hovering
  it offers Mark as unread (once read) and Delete notification, and an unread
  one has a dot. Opening one marks it read and goes to what it names."
  (:require [account.avatar.state]
            [app.views.snacks :as snacks]
            [board.contextbar.views.controls :as controls]
            [color-mode.state]
            [common.avatar :as avatar]
            [common.icon :as icon]
            [common.menu :as menu]
            [common.tooltip :refer [tooltip]]
            [items.views.titlebar :as titlebar]
            [notifications.state :as state]
            [reagent.core :as r]
            [red.content-size]
            [workspace.settings.state]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

;; ---------------------------------------------------------------------------
;; Empty states

(def ^:private empty-images
  "The pictures the empty states take turns with. Original: Zmi."
  (vec (for [[n width text] [[1 123 "Take a break, sip back and relax"]
                             [2 117 "Use this time to water your plants"]
                             [3 142 "Hit pause on work for a moment"]
                             [4 92 "Take a moment for the calm"]
                             [5 168 "Stretch your legs and calm your mind"]
                             [6 168 "Take a moment for some creative focus"]]]
         {:image (get {1 ["50aedba101c430597e511d64921f7b89" "8a198fdbc5023ead6ad770d40aa0fb74"]
                       2 ["0ad3ff9c1617c3341608cdd3df265fbe" "dc9386a86c499a462cdecb1c31febd56"]
                       3 ["eab87bb8d986fad05edbb6744568a37b" "243f74550f2634a78c5121b0a565088c"]
                       4 ["8d5c85ffca225aafbeb10017c1ebb3bf" "5cc4f5ab64859318c53d6f2a4a1bc3ea"]
                       5 ["3511af5a2ee9a3e4b44c2bff8c057217" "c49be5703d01c8ccde09374a3bfeaf7e"]
                       6 ["0b0612d1f95a831d98b5106f7112c6a7" "3c43a2e61fe660fb1e7d88c68b21198e"]}
                      n)
          :n n :width width :heading-text text})))

(def ^:private unread-image
  "Original: qIi."
  {:light "/s/images/inbox-unread@2x_46976460ace28ff75d423ff58e1ce81c.png"
   :dark "/s/images/inbox-unread@2x-dark_5602296131fe3d69be9c403ce56e9100.png"})

(defn- image-src [{:keys [n image]}]
  (let [[light dark] image]
    (if (= :dark (<sub :color-mode.state/effective-color-mode))
      (str "/s/images/inbox-empty-" n "@2x-dark_" dark ".png")
      (str "/s/images/inbox-empty-" n "@2x_" light ".png"))))

(defn- mode-src [{:keys [light dark]}]
  (if (= :dark (<sub :color-mode.state/effective-color-mode)) dark light))

(defn- next-image
  "The picture for this showing of an empty state: each showing takes the
  next one, counted in the browser under `k`. Original: $mi."
  [k]
  (r/with-let [n (let [stored (try (js/parseInt (or (js/localStorage.getItem k) "0") 10) (catch :default _ 0))]
                   (try (js/localStorage.setItem k (inc stored)) (catch :default _ nil))
                   (if (js/isNaN stored) 0 stored))]
    (nth empty-images (mod n (count empty-images)))))

(def ^:private empty-class
  "Original: cni."
  (css :display :flex :flex-direction :column :padding "16px" :text-align :center :text-wrap :balance :align-items :center))

(def ^:private image-class
  "Original: dni."
  (css :margin-bottom "16px" :max-width "100%" :height "auto" :display :block))

(def ^:private heading-class
  (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400 :line-height 1.4 "us-70ae1703")
      (css :color (v :fg-subtle))))

(def ^:private subtext-class
  (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1.4 "us-f3b60761")
      (css :color (v :fg-subtler))))

(defn- empty-picture
  "A picture, its words and `text` under them. Original: eni."
  [text]
  (let [{:keys [width heading-text] :as image} (next-image ":notifications.views/empty-view-idx")]
    [:div {:class empty-class :data-wc "notifications-empty"}
     [:img {:src (image-src image) :width width :class image-class :alt ""}]
     [:div {:class heading-class} heading-text]
     [:div {:class subtext-class} text]]))

(defn- unread-view
  "The main area while there are unread notifications: a link to the first.
  Original: sIi."
  [unread]
  [:div {:class (cx empty-class (css :cursor :pointer)) :role "link" :tab-index 0 :data-wc "inbox-unread"
         :on-click #(when-let [n (first (remove :read (<sub ::state/notifications)))]
                      (flow/dispatch ::state/open-notification (:notification-id n)))}
   [:img {:src (mode-src unread-image) :width 100 :class image-class :alt ""}]
   [:div {:class (cx heading-class (css :margin-bottom "8px"))}
    "You have " [:span {:class (css :font-weight 500)} (str unread " unread")] " "
    (if (= 1 unread) "notification" "notifications")]])

(defn- read-view
  "The main area once everything is read. Original: pIi."
  []
  (let [{:keys [width heading-text] :as image} (next-image ":notifications.views.root/unread-view-idx")]
    [:div {:class empty-class}
     [:img {:src (image-src image) :width width :class image-class :alt ""}]
     [:div {:class (cx heading-class (css :margin-bottom "8px"))} "You have 0 unread notifications"]
     [:span {:class subtext-class} heading-text]]))

(defn empty-view
  "What the main area says while no notification is open. Original: uIi
  with tIi."
  []
  (let [total (<sub ::state/total-count)
        unread (<sub ::state/visible-unread-count)]
    [:div {:data-wc "inbox-empty"
           :class (css :user-select :none :flex 1 :position :relative :display :flex :flex-direction :column
                       :justify-content :center :align-items :center :background-color (v :bg-canvas))}
     (cond (zero? total) [empty-picture "Notifications will appear to the left"]
           (pos? unread) [unread-view unread]
           :else [read-view])]))

;; ---------------------------------------------------------------------------
;; Rows

(defn- actor-text
  "What the notification says happened. Original: Amj."
  [{:keys [notification-reason actors]}]
  (let [names (keep #(not-empty (:name %)) actors)
        who (case (count names) 0 "Someone" 1 (first names) (str (first names) " and " (dec (count names)) " more"))]
    (str who " " (case notification-reason
                   "mention" "mentioned you"
                   "reply" "replied"
                   "assignment" "assigned you"
                   "share" "shared this with you"
                   "commented"))))

(def ^:private short-ago
  "Original: jmi, the inbox's short units."
  {:seconds (constantly "now") :minutes #(str % "m") :hours #(str % "h") :days #(str % "d") :weeks #(str % "w")
   :months #(str % "mo") :years #(str % "y") :decades #(str % "dec") :centuries #(str % "c")
   :millennia #(str % "mill") :report-past identity :report-future identity})

(defn- icon-button
  "An icon button with a tooltip: a row's action, the header's menu.
  Original: rmi."
  [{:keys [icon tooltip-text on-click class aria-haspopup]}]
  [tooltip {:tooltip tooltip-text :delay :long :alignment :bottom :distance 10}
   [:span {:class (cx (css :color (v :fg-subtler)) [(css "&:hover" {:color (v :fg-accent-purple)})])}
    [:button {:type "button" :aria-label tooltip-text :aria-haspopup aria-haspopup
              :class (cx (css :cursor :pointer) class)
              :on-click (fn [^js e] (.stopPropagation e) (.preventDefault e) (on-click e))}
     [icon/icon {:icon icon}]]]])

(defn- row-actions
  "Mark as unread and Delete notification, over the row's right end while it
  is hovered. Original: wmi with tmi and umi."
  [{:keys [read notification-id]} show? selected? last?]
  (r/with-let [over? (r/atom false)]
    [:div {:class (css :position :absolute :top 0 :right 0) :style {:bottom (if last? 0 -1)}
           :on-pointer-enter #(reset! over? true) :on-pointer-leave #(reset! over? false)}
     [:div {:class (cx (css :display :flex :align-items :flex-start :padding-left "24px" :margin-top "1px" :color (v :fg-subtler))
                       (if selected?
                         (css :background-image "linear-gradient(90deg, transparent 10%, var(--bg-subtle) 20%)")
                         (css :background-image "linear-gradient(90deg, transparent 10%, var(--bg-subtlest) 20%)"))
                       (when-not (or @over? show?) (css :visibility :hidden :pointer-events :none)))}
      (when read
        [icon-button {:icon :mark-unread-20 :tooltip-text "Mark as unread"
                      :class (css :padding-block "18px" :padding-right "4px" :padding-left "8px")
                      :on-click #(flow/dispatch ::state/set-read [notification-id] false)}])
      [icon-button {:icon :delete-outline-20 :tooltip-text "Delete notification"
                    :class (css :padding-block "18px" :padding-right "12px" :padding-left "4px")
                    :on-click #(flow/dispatch ::state/delete notification-id)}]]]))

(defn- notification-row
  "Original: Emi (the row and its divider) with Bmi (the link), Bmj (the
  avatar) and rni (the words)."
  [{:keys [notification-id read created title board-title excerpt actors removed] :as n} selected? last?]
  (r/with-let [hover? (r/atom false) focus? (r/atom false) show? (r/atom false) timer (atom nil)]
    (let [actor (first actors)
          av (or (<sub :account.avatar.state/service-avatar (:user-id actor)) {:name (:name actor)})]
      [:div {:class (cx "notification-list-item" (css :position :relative)
                        [(css "&:hover .notification-list-item-divider" {:opacity 0})]
                        (when selected? (cx "notification-list-item-selected"
                                            [(css "& .notification-list-item-divider" {:opacity 0})])))
             :on-mouse-enter (fn []
                               (reset! hover? true)
                               (some-> @timer js/clearTimeout)
                               (reset! timer (js/setTimeout #(reset! show? true) 300)))
             :on-mouse-leave (fn [] (reset! hover? false) (reset! show? false) (some-> @timer js/clearTimeout))
             :on-focus #(reset! focus? true) :on-blur #(reset! focus? false)}
       [:div {:class (cx (css :user-select :none) "notification-list-item-link" (css :display :block)
                         (css :background-color (v :bg-panel))
                         (css :padding-block "12px" :padding-inline "8px" :color (v :fg-base))
                         (css :border-radius "4px") (css :outline-style :none)
                         (cond selected? (css :background-color (v :bg-subtle))
                               (or @hover? @focus?) (css :background-color (v :bg-subtlest))))
              :role "link" :tab-index 0 :data-wc "notification-list-item" :data-notification-id (str notification-id)
              :data-read (boolean read)
              :on-click #(flow/dispatch ::state/open-notification notification-id)
              :on-key-down (fn [^js e] (when (= "Enter" (.-key e)) (flow/dispatch ::state/open-notification notification-id)))}
        [:div {:class (cx (css :display :flex :gap "12px" :flex 1)
                          (when (and read (not selected?)) (css :opacity ".6"))
                          (css :align-items :center))}
         ;; Original: F7 (Rgn): the avatar, at the top.
         [:div {:class (css :position :relative :padding-top "2px" :align-self :flex-start) :style {:height 36}}
          [avatar/avatar {:avatar (assoc av :user-id (:user-id actor)) :size 32}]]
         [:div {:class (css :display :flex :flex-direction :column :flex 1 :overflow :hidden)}
          [:div {:class (css :display :flex :line-height "15px" :margin-bottom "4px")}
           [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0")
                             (css :white-space :nowrap :overflow :hidden :text-overflow :ellipsis :flex 1 :padding-right "4px"))}
            (if removed "Private or removed file" (or (not-empty title) (not-empty board-title) "Untitled"))]
           ;; Original: ymi (kmi, the time, and imi, the unread mark).
           [:div
            [:span {:class (cx subtext-class (css :line-height :inherit :color (v :fg-subtle)))}
             (when created (snacks/humanize (.getTime ^js created) {:formatters* short-ago}))]
            (when-not read
              [:span {:data-wc "notification-unread" :aria-label "Unread"
                      :class (css :display :inline-block :border-radius "2px" :width "8px" :height "8px" :margin-left "3px"
                                  :background-color (v :bg-accent-purple) "us-e018e92a")}])]]
          [:div {:class (cx subtext-class (css :color (v :fg-subtle) :line-height "15px" :white-space :nowrap :overflow :hidden
                                               :text-overflow :ellipsis))}
           (actor-text n)]
          (when (seq excerpt)
            [:div {:class (cx subtext-class (css :color (v :fg-subtle) :line-height "15px" :white-space :nowrap :overflow :hidden
                                                 :text-overflow :ellipsis :margin-top "4px"))}
             excerpt])]]]
       [row-actions n @show? selected? last?]
       (when-not last?
         [:div {:class (cx "notification-list-item-divider"
                           (css :margin-inline "8px" :border-bottom-color (v :border-subtle) :border-bottom-width "1px"
                                :border-bottom-style :solid :pointer-events :none))}])])
    (finally (some-> @timer js/clearTimeout))))

;; ---------------------------------------------------------------------------
;; The header and the panel

(defn- actions-menu
  "Mark all as read, Delete all notifications, Settings…. Original: Tmi."
  []
  (let [shown? (pos? (<sub ::state/total-count))
        unread? (pos? (<sub ::state/unread-count))]
    [controls/popover {:size :medium :class (css :top "30px" :right "-4px" :width "210px" :z-index 800)}
     [:div {:role "menu" :data-wc "notifications-actions"}
      [menu/menu-item {:icon :check-square-outline-20 :title "Mark all as read" :disabled? (not unread?)
                       :container* :button :container-props {:type :button :role "menuitem"}
                       :on-click #(flow/dispatch ::state/mark-all-read)}]
      [menu/menu-item {:icon :delete-outline-20 :title "Delete all notifications" :danger? true :disabled? (not shown?)
                       :container* :button :container-props {:type :button :role "menuitem"}
                       :on-click #(flow/dispatch ::state/delete-all)}]
      (when-not (<sub :red.content-size/mini?)
        [menu/menu-item {:icon :settings-outline-20 :title "Settings…"
                         :container* :button :container-props {:type :button :role "menuitem"}
                         :on-click #(flow/dispatch :workspace.settings.state/open-settings :notifications)}])]]))

(defn- header-actions
  "Original: Vmi."
  []
  (r/with-let [open? (r/atom false)]
    [:div {:class (css :display :flex :position :relative)}
     [icon-button {:icon :obj-sliders-horz-20 :tooltip-text (when-not @open? "More actions") :aria-haspopup "menu"
                   :on-click (fn [e] (controls/toggle-on-click e open? :hide-on-escape? true))}]
     (when @open? [actions-menu])]))

(defn- header
  "The inbox's part of the titlebar: its icon, its name and its menu, as
  wide as the panel under it. Original: Wmi in a $W.s5 bar."
  []
  (let [mini? (<sub :red.content-size/mini?)
        width (<sub ::state/notifications-bar-width)]
    [titlebar/bar {:class (css :z-index 30) :style {:width width :min-width width}}
     [:div {:class (cx (css :display :flex :align-items :center :align-self :stretch :margin-left "-12px" :margin-right "-8px")
                       (when-not mini? (css :padding-right "18px"))
                       (css :flex 1)
                       (when-not mini? (css :border-right-color (v :border-subtle) :border-right-width "1px" :border-right-style :solid)))}
      [icon/icon {:icon :inbox-20 :class (css :color (v :fg-subtle) :margin-left "18px" :margin-right "6px")}]
      [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 500 :line-height 1 "us-4dbaa50b")
                        (css :line-height :inherit :user-select :none :flex-grow 1))}
       "Inbox"]
      [header-actions]]]))

(defn- list-body
  "Original: Rmi (a virtual list; reading near its end reads the next page)."
  []
  (let [notifications (<sub ::state/notifications)
        selected (<sub ::state/selected-notification-id)
        last-id (:notification-id (last notifications))]
    (cond
      (seq notifications)
      [:div {:class (css :flex 1 :overflow-y :auto :padding-top "8px" :padding-inline "8px" :padding-bottom "60px")
             :data-wc "notification-list"
             :on-scroll (fn [^js e]
                          (let [el (.-target e)]
                            (when (< (- (.-scrollHeight el) (.-scrollTop el) (.-clientHeight el)) 200)
                              (flow/dispatch ::state/fetch-more))))}
       (doall (for [n notifications]
                ^{:key (str (:notification-id n))}
                [:div {:class "notification-row-container"}
                 [notification-row n (= selected (:notification-id n)) (= last-id (:notification-id n))]]))]

      (and (<sub :red.content-size/mini?) (<sub ::state/loaded?))
      [:div {:class (css :display :flex :flex-direction :column :justify-content :center :align-items :center :flex-grow 1)}
       [empty-picture "No notifications yet"]])))

(defn inbox-bar
  "The panel of notifications, under the header. Original: ini."
  []
  (let [width (<sub ::state/notifications-bar-width)]
    [:div {:data-wc "inbox" :tab-index 0
           :class (css :background-color (v :bg-panel) :display :flex :flex-direction :column :outline-style :none
                       :overflow :hidden :border-right-color (v :border-subtle) :border-right-width "1px"
                       :border-right-style :solid :z-index 10)
           :style {:width width :min-width width}}
     [list-body]]))

(defn inbox-layout
  "The inbox root view: its header and panel on the left, and beside them
  `content` (the panes, with the open notification's item) or, while none is
  open, the empty states under the rest of the titlebar. Original: the
  :inbox and :notification root views (main.js:514224-514270)."
  [content]
  (let [selected? (some? (<sub ::state/selected-notification-id))]
    [:div {:class (css :display :flex :flex 1 :min-height 0 :min-width 0)}
     [:div {:class (css :display :flex :flex-direction :column :flex-shrink 0)}
      [header]
      [:div {:class (css :display :flex :flex 1 :min-height 0)} [inbox-bar]]]
     [:div {:class (css :display :flex :flex-direction :column :flex 1 :min-width 0 :position :relative)}
      ;; The panes stay mounted (hidden) while no notification is open, so opening one is quick.
      [:div {:class (if selected? (css :display :flex :flex 1 :min-height 0 :min-width 0) (css :display :none))} content]
      (when-not selected?
        [:<>
         [titlebar/bar {:class (css :z-index 20)}]
         [empty-view]])]]))
