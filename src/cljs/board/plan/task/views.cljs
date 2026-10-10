(ns board.plan.task.views
  "The page of a card (its task item): the title, the discussion, and a
  column of fields (link, notifications, assignee, color). Original: the
  task view (data-wc task-view) with task-fields.
  The original shows the title and description editors only for tasks whose
  document is loaded (Jjh, gated on a subscription that the local app never
  satisfies); here they are always drawn, the description in the board's rich
  text editor (a checklist's progress shows on the card), with a Tags field.
  Delete task asks to confirm (Confirm delete) and the page then says the task
  has been deleted, with Restore (the card stays, as in the original).
  The discussion's threads can be replied to, edited, quoted and resolved from
  this page (board.comment.discussion)."
  (:require [board.plan.fields :as fields]
            [board.plan.task.field-views :as field-views]
            [account.state.user]
            [app.api :as api]
            [board.comment.discussion :as discussion]
            [board.editor.views :as editor-views]
            [board.plan.task.object :as task-object]
            [board.plan.task.state :as state]
            [task.state.index]
            [task.state.text-options.full-screen]
            [red.keyboard.views :as kb]
            [editor.core.state.focus]
            [editor.core.views.input :as input]
            [common.icon :as icon]
            [items.state :as items]
            [items.state.ops]
            [items.state.pinlist]
            [items.url]
            [red.router]
            [items.views.content :as content]
            [reagent.core :as r]
            [theme.model]
            [theme.state]
            [items.model]
            [uni.flow :as flow :refer [<sub]]))

(flow/reg-sub ::tags
              ;; The tags of a task: [{:item-id :label}].
              (fn [db task]
                (vec (keep (fn [id]
                             (when-let [t (items/get-item db id)]
                               (when-not (:deleted t) {:item-id id :label (get-in t [:data :label])})))
                           (get-in task [:data :tag-ids])))))

(flow/reg-sub ::board-tags
              ;; The tags the board's task container has; the Tags field shows once there is one.
              (fn [db container-id]
                (vec (filter #(and (= :tag (:item-type %)) (not (:deleted %))) (vals (items/children db container-id))))))

(defn- delete-button
  "Delete task, asking first: a popover with Confirm delete. Original: P3g."
  [id]
  (r/with-let [open? (r/atom false)
               root (atom nil)
               listener (fn [^js e] (when (and @open? @root (not (.contains @root (.-target e)))) (reset! open? false)))
               _ (js/document.addEventListener "mousedown" listener true)]
    [:div {:class "us-4bff2973" :ref #(reset! root %)}
     [fields/field-button {:label "Delete task" :on-click #(swap! open? not)}
      [icon/icon {:icon :delete-outline-20}]]
     (when @open?
       [:div {:class "us-b714648c us-cb9d2777 us-795f0aa8 us-095ad1d2 us-601513f5 us-63afd5f5 us-19e1d385 us-85ebea18 us-c54f19f1"
              :style {"--shortcut-bg-color" "var(--us-bg-shortcut-elevated-d8f0b109)"
                      "--shortcut-color" "var(--us-fg-base-elevated-88b39708)"
                      :position "absolute" :top 44 :left "50%" :transform "translateX(-50%)" :z-index 5
                      :background "var(--us-bg-menu-elevated-78ed26b8)" :border-radius 6 :padding 6
                      :box-shadow "0 2px 8px rgba(0,0,0,.3)"}}
        [:button {:type "button" :data-wc "confirm-delete"
                  :class "us-089367ae us-55dfc0f6"
                  :style {:background "oklch(60% 0.1775 16)" :color "#fff" :border 0 :border-radius 4 :padding "8px 12px"
                          :font-size 14 :cursor "pointer"}
                  :on-click (fn [] (reset! open? false) (flow/dispatch ::state/delete-task id))}
         "Confirm delete"]])]
    (finally (js/document.removeEventListener "mousedown" listener true))))

(defn- deleted-banner
  "Over the page of a deleted task. Original: the banner with Restore."
  [id]
  [:div {:data-wc "task-deleted-banner"
         :style {:display "flex" :align-items "center" :justify-content "space-between" :height 48 :margin "30px 50px 0"
                 :padding "0 12px" :border-radius 2 :background "oklch(60% 0.1775 16)" :color "#fff"
                 :font-weight 700 :font-size 14}}
   [:div {:style {:display "flex" :align-items "center" :gap 8}}
    [icon/icon {:icon :delete-outline-20}]
    [:div "This task has been deleted"]]
   [:button {:type "button" :data-wc "restore-task"
             :style {:background "#fff" :color "oklch(60% 0.1775 16)" :border 0 :border-radius 3 :padding "3px 8px"
                     :font-weight 700 :cursor "pointer"}
             :on-click #(flow/dispatch ::state/restore-task id)}
    "Restore"]])

(defn- tags-field
  "The task's tags as chips, each with a button taking it off, and a field
  to add one (Enter)."
  [task]
  (r/with-let [draft (r/atom "")]
    (let [id (:item-id task)
          tags (<sub ::tags task)]
      [:div {:data-wc "task-tags"}
       [:label {:class "us-86e79ae0 us-68b53c54 us-697757cf us-6c6b3e92 us-25a13ba8 us-d568c145"} "Tags"]
       [:div {:style {:display "flex" :flex-wrap "wrap" :gap 6 :margin-top 4}}
        (for [{tag-id :item-id label :label} tags]
          ^{:key tag-id}
          [:span {:data-wc "task-tag"
                  :style {:display "inline-flex" :align-items "center" :gap 4 :padding "2px 4px 2px 8px" :border-radius 3
                          :border "1px solid rgba(15, 23, 31, 0.12)" :font-size 14}}
           label
           [:button {:type "button" :aria-label (str "Remove tag " label) :style {:border 0 :background "none" :cursor "pointer"}
                     :on-click #(flow/dispatch ::state/remove-tag id tag-id)}
            "×"]])
        [:input {:type "text" :placeholder "Add tag…" :aria-label "Add tag" :value @draft
                 :on-change #(reset! draft (.. % -target -value))
                 :on-key-down (fn [^js e]
                                (.stopPropagation e)
                                (when (= "Enter" (.-key e))
                                  (.preventDefault e)
                                  (flow/dispatch ::state/add-tag id @draft)
                                  (reset! draft "")))
                 :style {:border "1px solid rgba(15, 23, 31, 0.12)" :border-radius 3 :padding "2px 8px" :font-size 14 :width 110
                         :background "transparent"}}]]])))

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
      [fields/field-button {:label "Get link" :href (str "/" (items.model/item-slug task))} [icon/icon {:icon :link-20}]]
      [fields/field-button {:label (if following? "Stop receiving notifications for comments" "Receive notifications for comments")
                     :on-click #(flow/dispatch ::state/toggle-following id user-id)}
       [icon/icon {:icon :bell-20}]
       (when following?
         [icon/icon {:icon :check-square-fill-20 :width 15 :height 14
                     :class "us-353e2295 us-74dc83da us-92cab5c4 us-b7dcbe7c us-29a0b051 us-a68f1f9f us-c967222a"}])]
      ;; Favorites live on the server; without one (can-favorite? is false) the
      ;; star does nothing, as in the original run offline.
      (let [in? (<sub :items.state.pinlist/item-in-favorites? id)
            can? (<sub :items.state.pinlist/can-favorite? id)]
        [fields/field-button {:label (if in? "Remove from favorites" "Add to favorites")
                       :on-click (when can? #(flow/dispatch :items.state.pinlist/toggle-favorite id))}
         [icon/icon {:icon (if in? :obj-star-fill-20 :obj-star-outline-20)}]])
      [delete-button id]]
     ;; The custom fields (Status, Lead, Member), once the container has a config.
     [field-views/fields-block task]
     [:div
      [:label {:class "us-86e79ae0 us-68b53c54 us-697757cf us-6c6b3e92 us-25a13ba8 us-d568c145"} "Assignee"]
      [:div {:class "us-a7164f45 us-ead932ae"}
       [:button {:type "button" :class "us-978cff86 us-0874e10e us-089367ae us-9d6e4626 chip-86 us-86e79ae0 us-18c54492 us-74dc83da us-854b0364 us-49cc43dd us-68b53c54 us-095ad1d2 us-53606eab us-6c6b3e92 us-9eb61ebb us-5a2febe5"
                 :on-click #(flow/dispatch ::state/assign id (when-not assigned user-id))}
        [icon/icon {:icon :avatar-outline-20}]
        (if assigned "Local user" "Assign")]]]
     (when (seq (<sub ::board-tags (:parent-id task))) [tags-field task])
     [:div
      [:label {:class "us-86e79ae0 us-68b53c54 us-697757cf us-6c6b3e92 us-25a13ba8 us-d568c145"} "Color"]
      [:div {:class "us-095ad1d2 us-8153fe30 us-005f8337" :role "radiogroup"}
       (for [c fields/colors]
         ^{:key c} [fields/swatch theme c (= c color) #(flow/dispatch :items.state.ops/update-item id (fn [t] (assoc-in t [:data :card-color] c)))])]]]))

(defn- references
  "Where else the task is shown (cards on other boards, docs that embed it):
  \"Referenced in\" and a link to each. Nothing when it is shown nowhere else.
  Original: the references of task.state.index (item-ids-referencing-task-id)."
  [task]
  (let [files (->> (<sub :task.state.index/item-ids-referencing-task-id (:item-id task))
                   (keep #(<sub :items.state/item %))
                   (sort-by #(str (items.model/item-label %))))]
    (when (seq files)
      [:div {:data-wc "task-references" :style {:margin "0 50px 24px"}}
       [:label {:class "us-86e79ae0 us-68b53c54 us-697757cf us-6c6b3e92 us-25a13ba8 us-d568c145"} "Referenced in"]
       [:div {:style {:display "flex" :flex-direction "column" :gap 4 :margin-top 4}}
        (for [f files]
          ^{:key (str (:item-id f))}
          [:a {:href (red.router/path (<sub :items.url/labeled-route f)) :style {:color "inherit" :font-size 14}
               :on-click (fn [^js e] (.preventDefault e) (flow/dispatch :red.router/go (<sub :items.url/labeled-route f)))}
           (let [t (items.model/item-label f)] (if (seq t) t "untitled"))])]])))

(defn- discussion [task board-id]
  [:<>
   [:div {:class "us-a603c1c2 us-68b53c54"}
    [:div {:class "us-095ad1d2 us-201f068d"}
     [icon/icon {:icon :comment-fill-2-12 :height 11 :class "us-88260d98"}]
     [:div {:class "us-d2d58098 us-3cab86ec us-e0a3e778 us-1c68eee1 us-2f32db7d us-e99d3d96 us-aaf4226e"} "Discussion"]]]
   ;; The threads of the task, each with its replies and a Reply… box, and
   ;; Start a new thread…; they are written in place. Original: m1h and v2h.
   [:div {:class "us-4bff2973 us-bd090929"}
    [discussion/threads {:file-id board-id} (:item-id task)]]])

(defn- title-field [task]
  (r/with-let [draft (r/atom nil)]
    [:input {:type "text" :placeholder "Add title" :aria-label "Title"
             :value (or @draft (get-in task [:data :title] ""))
             :on-change #(reset! draft (.. % -target -value))
             :on-blur (fn [] (when @draft (flow/dispatch ::state/set-title (:item-id task) @draft) (reset! draft nil)))
             :on-key-down (fn [^js e] (when (= "Enter" (.-key e)) (.blur (.-target e))))
             :style {:font-family "Dinsical, system-ui, sans-serif" :font-size 32 :font-weight 700 :border 0 :outline 0
                     :background "transparent" :width "100%" :color "var(--us-fg-base-3a2db074)"}}]))

(defn- description-field
  "The description in its own rich text editor (as a note's): paragraphs,
  headings, lists, checklists, marks and links; saved when the editor loses
  the focus or the page goes."
  [task]
  (r/with-let [draft-id (random-uuid)
               task-id (:item-id task)
               _ (swap! flow/app-db
                        (fn [db]
                          (assoc-in db [:editor.core.views.input/drafts draft-id]
                                    {:item-id draft-id
                                     :data {:object-type :page
                                            :content (let [blocks (task-object/description-blocks (get-in task [:data :description]))]
                                                       (if (seq blocks)
                                                         (into {} blocks)
                                                         {(random-uuid) {:tag :p :idx "1" :content []}}))}})))
               ;; Only a description that changed is saved: a blur on the empty one saves nothing
               ;; (it would tell the card about a description it doesn't have).
               save! (fn []
                       (let [db @flow/app-db
                             blocks (fields/description-blocks-of db draft-id)
                             blank? (every? (fn [[_ b]] (and (= :p (:tag b)) (empty? (:content b)))) blocks)
                             saved (get-in (items/get-item db task-id) [:data :description] {})]
                         (when-not (or (= (into {} blocks) saved) (and blank? (empty? saved)))
                           (flow/dispatch ::state/set-description-blocks task-id blocks))))]
    (let [draft (<sub :editor.core.views.input/draft draft-id)]
      [:div {:data-wc "task-description" :class "us-44a0e978"
             :style {:cursor "text" :min-height 80 "--ideal-text-width" "100%"
                     "--color-text" "oklch(33% 0.029558 248)" "--color-placeholder" "oklch(62% 0.03 248)"
                     :font-family "Dinsical, system-ui, sans-serif" :font-size 16}
             :on-blur (fn [^js e]
                        (when-not (.contains (.-currentTarget e) (.-relatedTarget e))
                          (save!)
                          (when (:editor.core.state.focus/focused-editor-id @flow/app-db)
                            (flow/dispatch :editor.core.state.focus/clear-focus))))
             :on-key-down (fn [^js e] (.stopPropagation e))}
       (when draft [editor-views/comment-editor-view {:file-id nil :page? true :text-options :task} draft])])
    (finally
      (save!)
      (swap! flow/app-db input/drop-draft draft-id))))

(defn page [task]
  (let [container (<sub :items.state/item (:parent-id task))
        board-id (:parent-id container)]
    [:div {:class "us-095ad1d2 us-687a0a88 us-4c8942f4 viewport24 us-29a0b051 us-2c0f3c06 us-a7b331c0 us-4f9e728c us-4275dd15 us-7a44c297 us-214c9520 us-188b6835 us-81a6dee4 us-39d5c7d0 us-b8888cf2"}
     [:div {:class "us-44a0e978"}
      [:div {:data-wc "task-view"
             :class "us-70486abe us-095ad1d2 us-a7164f45 us-4bff2973 us-e876de3c us-4286499f us-5fceb550 us-53606eab"
             :style {:background "var(--us-bg-page-b93984ee)"}}
       ;; (The text size and width: mod = larger, mod - smaller.)
       ;; Escape closes the page, back to the board. Original: the task dialog's :close-on-esc?.
       (when-let [board (<sub :items.state/item board-id)]
         (let [route (<sub :items.url/labeled-route board)]
           [kb/bindings {"esc" #(do (flow/dispatch :red.router/go route) true)}]))
       [kb/bindings {"defmod-=" #(do (flow/dispatch :task.state.text-options.full-screen/scale-up) true)
                     "defmod-+" #(do (flow/dispatch :task.state.text-options.full-screen/scale-up) true)
                     "defmod--" #(do (flow/dispatch :task.state.text-options.full-screen/scale-down) true)}]
       [:div {:class "us-095ad1d2 us-4c8942f4 us-c54375ed us-969368ba us-8a5ccbd4"
              ;; (The page is as wide as the text, and the margins round it.)
              :style {:width (+ 100 (:ideal-text-width (<sub :task.state.text-options.full-screen/metrics)))}}
        (when (:deleted task) [deleted-banner (:item-id task)])
        [:div {:class "us-4bff2973 us-44a0e978"}
         [title-field task]
         (when (api/server-mode?) [:div {:style {:margin "6px 50px 16px"}} [description-field task]])]
        [references task]
        [:div {:class "us-ae439469" :style {:margin-left 50 :margin-right 50 :margin-bottom 50}}
         [discussion task board-id]]]
       [:div {:class "us-dfd90de8 us-1eb654e6 us-61bb2c20"}]
       [fields task board-id]]]]))

(defmethod content/content* :task [item _opts] [page item])
