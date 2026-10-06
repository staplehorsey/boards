(ns board.plan.task.views
  "The page of a card (its task item): the title, the discussion, and a
  column of fields (link, notifications, assignee, color). Original: the
  task view (data-wc task-view) with task-fields.
  The original shows the title and description editors only for tasks whose
  document is loaded (Jjh, gated on a subscription that the local app never
  satisfies), so they and the tag and due date fields are not drawn here.
  TODO(port): replying in the discussion's threads from this page."
  (:require [account.state.user]
            [board.comment.box :as box]
            [board.comment.state :as comments]
            [board.plan.task.state :as state]
            [common.icon :as icon]
            [items.state :as items]
            [items.state.ops]
            [items.url]
            [items.views.content :as content]
            [reagent.core :as r]
            [theme.model]
            [theme.state]
            [items.model]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private colors
  [:white :light-gray :silver :default :blue :whimsy-blue :dark-purple :purple :green :dark-green :brown :pale-red
   :red :orange :yellow])

(defn- field-button [{:keys [label href on-click]} & children]
  (let [props {:aria-description label
               :class "us-18c54492 us-854b0364 us-571392bc us-68b53c54 us-089367ae us-095ad1d2 us-53606eab us-4bff2973 us-7d5ebb66"
               :style {:background-color "var(--us-bg-raised-fb5336af)" :border "1px solid rgba(15, 23, 31, 0.06)"
                       :box-shadow "rgba(15, 23, 31, 0.06) 0px 2px 3px" :height 40 :width 50}}]
    (into (if href
            [:a (assoc props :href href :on-click (fn [^js e] (.preventDefault e) (when on-click (on-click))))]
            [:button (assoc props :on-click on-click)])
          children)))

(defn- swatch [theme color selected? on-click]
  (let [fill (theme.model/csscol (theme.model/resolve-theme theme) color)
        name (get-in theme.model/default-theme [:colors color :name])]
    [:button {:role "radio" :aria-checked selected? :aria-label name :aria-description name :type "button"
              :class "us-089367ae" :on-click on-click}
     [:svg {:width 34 :height 34 :viewBox "0 0 34 34"}
      [:circle {:cx 17 :cy 17 :r 8 :stroke fill :stroke-width 8 :fill (if selected? "#FFFFFF" fill)}]]]))

(defn- fields [task board-id]
  (let [id (:item-id task)
        user-id (<sub :account.state.user/user-id)
        followers (get-in task [:data :follower-ids])
        following? (contains? (set followers) user-id)
        assigned (get-in task [:data :assigned-to])
        color (get-in task [:data :card-color] :blue)
        theme (<sub :theme.state/theme board-id)]
    [:aside {:data-wc "task-fields"
             :class "us-a98450e8 us-6d84bb2f us-095ad1d2 us-4c8942f4 us-c54375ed us-969368ba us-d6fb7f26 us-4bff2973 us-dec7bf07 us-7162186e"
             :style {:background "transparent" :box-shadow "none" :padding 30 :width 340}}
     [:div {:class "us-095ad1d2 us-201f068d"}
      [field-button {:label "Get link" :href (str "/" (items.model/item-slug task))} [icon/icon {:icon :link-20}]]
      [field-button {:label (if following? "Stop receiving notifications for comments" "Receive notifications for comments")
                     :on-click #(flow/dispatch ::state/toggle-following id user-id)}
       [icon/icon {:icon :bell-20}]
       (when following?
         [icon/icon {:icon :check-square-fill-20 :width 15 :height 14
                     :class "us-353e2295 us-74dc83da us-92cab5c4 us-b7dcbe7c us-29a0b051 us-a68f1f9f us-c967222a"}])]
      ;; Favorites live on the server; without one the star does nothing, as in the
      ;; original run offline. TODO(server): add and remove favorites: lane M's items.state.pinlist
      ;; (toggle-favorite, item-in-favorites?) is not on this branch yet; wire the star to it once merged.
      [field-button {:label "Add to favorites"}
       [icon/icon {:icon :obj-star-outline-20}]]
      [:div {:class "us-4bff2973"}
       [field-button {:label "Delete task" :on-click #(flow/dispatch ::state/delete-task id)}
        [icon/icon {:icon :delete-outline-20}]]]]
     [:div
      [:label {:class "us-86e79ae0 us-68b53c54 us-697757cf us-6c6b3e92 us-25a13ba8 us-d568c145"} "Assignee"]
      [:div {:class "us-a7164f45 us-ead932ae"}
       [:button {:type "button" :class "us-978cff86 us-0874e10e us-089367ae us-9d6e4626 chip-86 us-86e79ae0 us-18c54492 us-74dc83da us-854b0364 us-49cc43dd us-68b53c54 us-095ad1d2 us-53606eab us-6c6b3e92 us-9eb61ebb us-5a2febe5"
                 :on-click #(flow/dispatch ::state/assign id (when-not assigned user-id))}
        [icon/icon {:icon :avatar-outline-20}]
        (if assigned "Local user" "Assign")]]]
     [:div
      [:label {:class "us-86e79ae0 us-68b53c54 us-697757cf us-6c6b3e92 us-25a13ba8 us-d568c145"} "Color"]
      [:div {:class "us-095ad1d2 us-8153fe30 us-005f8337" :role "radiogroup"}
       (for [c colors]
         ^{:key c} [swatch theme c (= c color) #(flow/dispatch :items.state.ops/update-item id (fn [t] (assoc-in t [:data :card-color] c)))])]]]))

(defn- discussion [task board-id]
  (r/with-let [composing? (r/atom false)]
    (let [id (:item-id task)
          user-id (<sub :account.state.user/user-id)
          vk {:file-id board-id}
          threads (<sub ::state/threads board-id id)]
      [:<>
       [:div {:class "us-a603c1c2 us-68b53c54"}
        [:div {:class "us-095ad1d2 us-201f068d"}
         [icon/icon {:icon :comment-fill-2-12 :height 11 :class "us-88260d98"}]
         [:div {:class "us-d2d58098 us-3cab86ec us-e0a3e778 us-1c68eee1 us-2f32db7d us-e99d3d96 us-aaf4226e"} "Discussion"]]]
       [:div {:class "us-4bff2973 us-bd090929"}
        (for [root threads]
          ^{:key (:item-id root)}
          [:div {:style {:margin-bottom 12}}
           [box/comment-row vk root true (comments/resolved? root) false]
           (for [c (<sub ::comments/replies vk (:item-id root))]
             ^{:key (:item-id c)} [box/comment-row vk c false (comments/resolved? root) false])])
        (if @composing?
          [box/composer {:user-id user-id :placeholder "Start a new thread…"
                         :on-send (fn [text]
                                    (flow/dispatch ::state/start-thread vk id text)
                                    (reset! composing? false))
                         :on-cancel #(reset! composing? false)}]
          [:div {:class "us-095ad1d2 us-4a125309"}
           [box/avatar user-id]
           [:div {:class "us-687a0a88 us-8a5ccbd4"}
            [:button {:class "us-65cc9983 us-6af6dbd8 us-6de7c6ef us-034b54e1 us-a7f9494e us-3cadfafb us-4286499f us-968353c9 us-5a744908 us-d4360c54"
                      :on-click #(reset! composing? true)} "Start a new thread…"]]])]])))

(defn- title-field [task]
  (r/with-let [draft (r/atom nil)]
    [:input {:type "text" :placeholder "Add title" :aria-label "Title"
             :value (or @draft (get-in task [:data :title] ""))
             :on-change #(reset! draft (.. % -target -value))
             :on-blur (fn [] (when @draft (flow/dispatch ::state/set-title (:item-id task) @draft) (reset! draft nil)))
             :on-key-down (fn [^js e] (when (= "Enter" (.-key e)) (.blur (.-target e))))
             :style {:font-family "Dinsical, system-ui, sans-serif" :font-size 32 :font-weight 700 :border 0 :outline 0
                     :background "transparent" :width "100%" :color "var(--us-fg-base-88b39708, inherit)"}}]))

(defn page [task]
  (let [container (<sub :items.state/item (:parent-id task))
        board-id (:parent-id container)]
    [:div {:class "us-095ad1d2 us-687a0a88 us-4c8942f4 viewport24 us-29a0b051 us-2c0f3c06 us-a7b331c0 us-4f9e728c us-4275dd15 us-7a44c297 us-214c9520 us-188b6835 us-81a6dee4 us-39d5c7d0 us-b8888cf2"}
     [:div {:class "us-44a0e978"}
      [:div {:data-wc "task-view"
             :class "us-70486abe us-095ad1d2 us-a7164f45 us-4bff2973 us-e876de3c us-4286499f us-5fceb550 us-53606eab"
             :style {:background "var(--us-bg-page-b93984ee)"}}
       [:div {:class "us-095ad1d2 us-4c8942f4 us-c54375ed us-969368ba us-8a5ccbd4" :style {:width 800}}
        [:div {:class "us-4bff2973 us-44a0e978"} [title-field task]]
        [:div {:class "us-ae439469" :style {:margin-left 50 :margin-right 50 :margin-bottom 50}}
         [discussion task board-id]]]
       [:div {:class "us-dfd90de8 us-1eb654e6 us-61bb2c20"}]
       [fields task board-id]]]]))

(defmethod content/content* :task [item _opts] [page item])
