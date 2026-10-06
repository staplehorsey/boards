(ns board.plan.note.views
  "A note's modal: opened over the board by a note's Expand card, or a click
  on a note in a board that can't be edited. It shows the note's title and
  description, its discussion and a column of fields (link, notifications,
  assignee, color). Original: the note modal of board.plan.note
  (board.plan.note.state/modal, expanded-note and its views).
  The description is edited in the board's rich text editor (the original's
  board.plan.note.editor.*); the title in a text field. The description's
  text size and column width are the user's note text options
  (board.plan.note.editor.state.text-options), changed with mod = and mod -."
  (:require [account.state.user]
            [board.comment.box :as box]
            [board.comment.state :as comments]
            [board.editor.views :as editor-views]
            [editor.core.state.focus]
            [editor.core.views.input :as input]
            [board.plan.note.canvas]
            [board.plan.note.editor.state.text-options :as text-options]
            [board.plan.note.object :as object]
            [board.plan.note.state :as state]
            [common.dialog :refer [dialog]]
            [common.icon :as icon]
            [items.state]
            [red.keyboard.views :as kb]
            [reagent.core :as r]
            [theme.model]
            [theme.state]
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

(defn- fields [board-id note editable?]
  (let [id (:item-id note)
        user-id (<sub :account.state.user/user-id)
        following? (contains? (set (get-in note [:data :follower-ids])) user-id)
        assigned (get-in note [:data :assignee-id])
        color (object/color note)
        theme (<sub :theme.state/theme board-id)]
    [:aside {:data-wc "note-fields"
             :class "us-a98450e8 us-6d84bb2f us-095ad1d2 us-4c8942f4 us-c54375ed us-969368ba us-d6fb7f26 us-4bff2973 us-dec7bf07 us-7162186e"
             :style {:background "transparent" :box-shadow "none" :padding 30 :width 300}}
     [:div {:class "us-095ad1d2 us-201f068d"}
      [field-button {:label "Receive notifications for comments" :on-click #(flow/dispatch ::state/toggle-following board-id id user-id)}
       [icon/icon {:icon :bell-20}]
       (when following?
         [icon/icon {:icon :check-square-fill-20 :width 15 :height 14
                     :class "us-353e2295 us-74dc83da us-92cab5c4 us-b7dcbe7c us-29a0b051 us-a68f1f9f us-c967222a"}])]
      (when editable?
        [:div {:class "us-4bff2973"}
         [field-button {:label "Delete card" :on-click #(flow/dispatch ::state/delete-note board-id id)}
          [icon/icon {:icon :delete-outline-20}]]])]
     [:div
      [:label {:class "us-86e79ae0 us-68b53c54 us-697757cf us-6c6b3e92 us-25a13ba8 us-d568c145"} "Assignee"]
      [:div {:class "us-a7164f45 us-ead932ae"}
       [:button {:type "button" :disabled (not editable?)
                 :class "us-978cff86 us-0874e10e us-089367ae us-9d6e4626 chip-86 us-86e79ae0 us-18c54492 us-74dc83da us-854b0364 us-49cc43dd us-68b53c54 us-095ad1d2 us-53606eab us-6c6b3e92 us-9eb61ebb us-5a2febe5"
                 :on-click #(flow/dispatch ::state/assign board-id id (when-not assigned user-id))}
        [icon/icon {:icon :avatar-outline-20}]
        (if assigned "Local user" "Assign")]]]
     (when editable?
       [:div
        [:label {:class "us-86e79ae0 us-68b53c54 us-697757cf us-6c6b3e92 us-25a13ba8 us-d568c145"} "Color"]
        [:div {:class "us-095ad1d2 us-8153fe30 us-005f8337" :role "radiogroup"}
         (for [c colors]
           ^{:key c} [swatch theme c (= c color) #(flow/dispatch ::state/set-color board-id id c)])]])]))

(defn- reply-box
  "Under a thread: a Reply… button that opens a box for the reply."
  [vk note-id thread-id user-id]
  (r/with-let [replying? (r/atom false)]
    (if @replying?
      [box/composer {:user-id user-id :light? true :placeholder "Reply…"
                     :on-send (fn [text]
                                (flow/dispatch ::state/reply-to-thread vk note-id thread-id text)
                                (reset! replying? false))
                     :on-cancel #(reset! replying? false)}]
      [:div {:class "us-095ad1d2 us-4a125309" :style {:margin-top 6}}
       [box/avatar user-id]
       [:div {:class "us-687a0a88 us-8a5ccbd4"}
        [:button {:class "us-65cc9983 us-6af6dbd8 us-6de7c6ef us-034b54e1 us-a7f9494e us-3cadfafb us-4286499f us-968353c9 us-5a744908 us-d4360c54"
                  :data-wc "note-reply" :on-click #(reset! replying? true)} "Reply…"]]])))

(defn- discussion [board-id note]
  (r/with-let [composing? (r/atom false)]
    (let [id (:item-id note)
          user-id (<sub :account.state.user/user-id)
          vk {:file-id board-id}
          threads (<sub ::state/threads board-id id)
          ;; (Read here, not while the rows are built: the rows are made after this renders.)
          replies (into {} (map (fn [root] [(:item-id root) (vec (<sub ::comments/replies vk (:item-id root)))])) threads)]
      [:<>
       [:div {:class "us-a603c1c2 us-68b53c54"}
        [:div {:class "us-095ad1d2 us-201f068d"}
         [icon/icon {:icon :comment-fill-2-12 :height 11 :class "us-88260d98"}]
         [:div {:class "us-d2d58098 us-3cab86ec us-e0a3e778 us-1c68eee1 us-2f32db7d us-e99d3d96 us-aaf4226e"} "Discussion"]]]
       ;; (The comments' text is set for the dark box of a board's thread: here it's on the modal's light ground.)
       [:style "[data-wc=\"note-discussion\"] [data-wc=\"comment-container\"] p, [data-wc=\"note-discussion\"] [data-wc=\"comment-container\"] blockquote { color: oklch(33% 0.029558 248) !important; }"]
       [:div {:class "us-4bff2973 us-bd090929" :data-wc "note-discussion"}
        (for [root threads]
          ^{:key (:item-id root)}
          [:div {:style {:margin-bottom 12}}
           [box/comment-row vk root true (comments/resolved? root) false true]
           (for [c (get replies (:item-id root))]
             ^{:key (:item-id c)} [box/comment-row vk c false (comments/resolved? root) false true])
           (when-not (comments/resolved? root)
             [reply-box vk id (:item-id root) user-id])])
        (if @composing?
          [box/composer {:user-id user-id :light? true :placeholder "Start a new thread…"
                         :on-send (fn [text]
                                    (flow/dispatch ::state/start-thread vk id text)
                                    (reset! composing? false))
                         :on-cancel #(reset! composing? false)}]
          [:div {:class "us-095ad1d2 us-4a125309"}
           [box/avatar user-id]
           [:div {:class "us-687a0a88 us-8a5ccbd4"}
            [:button {:class "us-65cc9983 us-6af6dbd8 us-6de7c6ef us-034b54e1 us-a7f9494e us-3cadfafb us-4286499f us-968353c9 us-5a744908 us-d4360c54"
                      :on-click #(reset! composing? true)} "Start a new thread…"]]])]])))

(defn- title-field [board-id note editable?]
  (r/with-let [draft (r/atom nil)]
    [:input {:type "text" :placeholder "Add title" :aria-label "Title" :read-only (not editable?)
             :value (or @draft (object/title-of note))
             :on-change #(reset! draft (.. % -target -value))
             :on-blur (fn [] (when @draft (flow/dispatch ::state/set-title board-id (:item-id note) @draft) (reset! draft nil)))
             :on-key-down (fn [^js e]
                           ;; (Escape goes on to close the modal.)
                           (when-not (= "Escape" (.-key e)) (.stopPropagation e))
                           (when (= "Enter" (.-key e)) (.blur (.-target e))))
             :style {:font-family "Dinsical, system-ui, sans-serif" :font-size 28 :font-weight 700 :border 0 :outline 0
                     :background "transparent" :width "100%" :color "var(--us-fg-base-88b39708, inherit)"}}]))

(defn- description-blocks-of
  "The blocks a description draft holds, in order: [[id block] …]."
  [db draft-id]
  (vec (sort-by (comp str :idx val) (get-in db [:editor.core.views.input/drafts draft-id :data :content]))))

(defn- description-field
  "The description in its own rich text editor: paragraphs, headings, lists,
  marks and links as the markdown shortcuts and the keys make them, saved
  once the editor loses the focus or the modal closes. Without write access
  it is shown as text. Original: board.plan.note.editor.*."
  [board-id note editable?]
  (if-not editable?
    [:div {:data-wc "note-description" :style {:white-space "pre-wrap" :font-size 16 :min-height 80}}
     (object/description-text note)]
    (r/with-let [draft-id (random-uuid)
                 note-id (:item-id note)
                 _ (swap! flow/app-db
                          (fn [db]
                            (assoc-in db [:editor.core.views.input/drafts draft-id]
                                      {:item-id draft-id
                                       :data {:object-type :page
                                              :content (let [blocks (object/description-blocks note)]
                                                         (if (seq blocks)
                                                           (into {} blocks)
                                                           {(random-uuid) {:tag :p :idx "1" :content []}}))}})))
                 save! (fn []
                         (flow/dispatch ::state/set-description-blocks board-id note-id
                                        (description-blocks-of @flow/app-db draft-id)))]
      (let [draft (<sub :editor.core.views.input/draft draft-id)
            metrics (<sub ::text-options/metrics)]
        [:div {:data-wc "note-description" :class "us-44a0e978"
               :style {:cursor "text" :min-height 80 "--ideal-text-width" "100%"
                       "--color-text" "oklch(33% 0.029558 248)" "--color-placeholder" "oklch(62% 0.03 248)"
                       :font-family "Dinsical, system-ui, sans-serif" :font-size (:font-size metrics)}
               :on-blur (fn [^js e]
                          ;; (Leaving for another part of the field is not leaving it.)
                          (when-not (.contains (.-currentTarget e) (.-relatedTarget e))
                            (save!)
                            (flow/dispatch :editor.core.state.focus/clear-focus)))
               :on-key-down (fn [^js e] (.stopPropagation e))}
         (when draft [editor-views/comment-editor-view {:file-id nil :page? true :text-options :note} draft])])
      (finally
        (save!)
        (swap! flow/app-db input/drop-draft draft-id)))))

(defn modal
  "The expanded note's modal, over the board `vk`, while one is open for it.
  Original: the :board.plan.note.state/modal."
  [{:keys [file-id]}]
  (let [{:keys [note-id] modal-file :file-id} (<sub ::state/modal)
        {:keys [ideal-text-width]} (<sub ::text-options/metrics)]
    (when (and note-id (= modal-file file-id))
      (when-let [note (<sub :items.state/item file-id note-id)]
        (let [editable? (<sub ::state/expanded-note-editable? file-id)]
          [dialog {:on-close #(flow/dispatch ::state/close-note-modal) :aria-labelledby "note-title"}
           [:div {:data-wc "note-view" :role "document"
                  :class "us-095ad1d2 us-a7164f45 us-4bff2973 us-e876de3c us-53606eab"
                  :style {:background "var(--us-bg-page-b93984ee)" :border-radius 6 :max-width "calc(100vw - 40px)" :width "auto"
                          :box-shadow "0 8px 32px rgba(0,0,0,.25)"}
                  :on-mouse-down #(.stopPropagation %)}
            ;; (The text size and width: mod = larger, mod - smaller. Original: g3g.)
            [kb/bindings {"defmod-=" #(do (flow/dispatch ::text-options/scale-up) true)
                          "defmod-+" #(do (flow/dispatch ::text-options/scale-up) true)
                          "defmod--" #(do (flow/dispatch ::text-options/scale-down) true)}]
            [:div {:class "us-095ad1d2 us-4c8942f4 us-c54375ed us-969368ba us-8a5ccbd4"
                   :style {:width (+ 60 ideal-text-width) :max-width "calc(100vw - 340px)"}}
             [:div {:id "note-title" :style {:padding "24px 30px 0"}} [title-field file-id note editable?]]
             [:div {:style {:padding "6px 30px 16px"}} [description-field file-id note editable?]]
             [:div {:class "us-ae439469" :style {:margin "0 30px 30px"}} [discussion file-id note]]]
            [fields file-id note editable?]]])))))
