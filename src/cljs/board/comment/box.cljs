(ns board.comment.box
  "The comment badges and the comment box. Original: Y_h/H_h (badges) and
  X_h (the box beside a badge).
  TODO(port): clusters of badges (S_h), the rich text editor in the box (it
  uses a plain text area here, as the editor is bound to board objects),
  emoji reactions, quoting and copying links, and flipping the box at the
  screen edge."
  (:require [account.avatar.state]
            [board.editor.views :as editor-views]
            [editor.core.views.input :as input]
            [account.state.user]
            [board.comment.state :as state]
            [board.viewport.state :as viewport]
            [clojure.string :as str]
            [common.icon :as icon]
            [common.menu :as menu]
            [items.state]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- initial [user-id]
  (or (some-> (<sub :account.avatar.state/user-avatar user-id) :initials) "L"))

(defn anchor
  "Where a thread's badge sits on the board: the top right of the object it is
  on, or the point it was placed at. Original: O5b."
  [object data]
  (if object
    (let [{:keys [x y width]} (get-in object [:data :rect])] {:x (+ x width) :y y})
    (:pos data)))

(defn- badge-at
  "A badge centered at `at` showing `initial`, with a status mark."
  [{:keys [x y]} zoom initial status {:keys [on-click key active?]}]
  (let [cx* x
        cy* y
        k #(/ % zoom)
        opacity (if active? 1 0.5)]
    [:g (cond-> {:class (cx (css :cursor :pointer) "us-9174a1b2") :style {:filter "url(\"#badge-shadow-resting\")"}
                 :on-mouse-down #(.stopPropagation %)}
          on-click (assoc :on-click on-click)
          key (assoc :key key))
     [:g
      [:g
       [:circle {:cx cx* :cy cy* :r (k 19) :style {:fill "var(--us-bg-panel-de7da6f4)"}}]
       [:g {:opacity opacity}
        [:g [:circle {:cx cx* :cy cy* :r (k 16.15)}]
         [:text {:x cx* :y (+ cy* (k 4.94)) :fill "#FFFFFF" :font-size (k 12.92) :font-weight 500 :text-anchor "middle"}
          initial]]]]
      (when status
        [:g {:opacity opacity}
         [:circle {:cx (+ cx* (k 14.25)) :cy (+ cy* (k 14.25)) :r (k 10.45) :style {:fill "var(--us-bg-actionbar-92bb404d)"}}]
         [:circle {:cx (+ cx* (k 14.25)) :cy (+ cy* (k 14.25)) :r (k 8.45) :opacity 1 :fill "oklch(51% 0.255129 301)"}]
         [:svg {:x (+ cx* (k 10.25)) :y (+ cy* (k 10.25)) :width (k 9) :height (k 9) :overflow "visible"}
          [icon/icon {:icon (if (= status :pen) :pen-outline-12 :check-12) :width (k 9) :height (k 9) :color "#FFFFFF"}]]])]]))

(defn badge
  "A thread's badge at its anchor. Original: H_h."
  [vk root zoom]
  (let [object (<sub ::state/object (:file-id vk) (get-in root [:data :attached-to-id]))
        at (anchor object (:data root))]
    (when at
      (let [open (<sub ::state/open)
            resolved? (state/resolved? root)
            composing? (and (= (:item-id root) (:thread-id open)) (or (:reply? open) (:editing open)))
            status (cond resolved? :check composing? :pen)]
        [badge-at at zoom (initial (get-in root [:data :user-id])) status
         {:active? (= (:item-id root) (:thread-id open))
          :on-click (fn [^js e]
                      (.stopPropagation e)
                      (if (= (:item-id root) (:thread-id open))
                        (flow/dispatch ::state/close)
                        (flow/dispatch ::state/open-thread (:item-id root))))}]))))

(defn pending-badge
  "The badge of a first comment being written, with its pen. Original: Y_h."
  [vk zoom]
  (let [{:keys [object-id thread-id pos]} (<sub ::state/open)]
    (when-not thread-id
      (let [object (when object-id (<sub ::state/object (:file-id vk) object-id))
            at (anchor object {:pos pos})]
        (when at
          [badge-at at zoom (initial (<sub :account.state.user/user-id)) :pen {:active? true}])))))

(defn avatar [user-id]
  [:span {:class "us-697757cf us-2f32db7d us-9bf275d2 us-cdd54229 us-cd29fd7d"}
   [:span {:class "us-4bff2973 us-095ad1d2 us-53606eab us-18c54492 us-4a6deca1 us-d2af444c us-a3eef560"}
    [:span {:class "avatar-color-circle us-29a0b051 us-697757cf us-2c0f3c06 us-a7b331c0 us-4f9e728c us-4275dd15 us-638377f9 us-14d2eb58"
            :style {:background-color "oklch(0.85 0.019119 248)"}}]
    [:span {:class "us-4bff2973 us-3a7d77d5 us-16a2eb64 us-51e6b99c us-3cab86ec us-438d3d57"} (initial user-id)]]])

(defn- ago [t]
  (let [ms (if (and t (.-getTime ^js t)) (- (js/Date.now) (.getTime ^js t)) 0)
        m (js/Math.floor (/ ms 60000))]
    (cond (< m 1) "moments ago"
          (< m 60) (str m (if (= m 1) " minute ago" " minutes ago"))
          (< m 1440) (let [h (js/Math.floor (/ m 60))] (str h (if (= h 1) " hour ago" " hours ago")))
          :else (let [d (js/Math.floor (/ m 1440))] (str d (if (= d 1) " day ago" " days ago"))))))

(def ^:private text-style
  {:font-family "Dinsical, system-ui, sans-serif" :font-size 16 :line-height "22px" :color "oklch(1 0 248)"})

(defn composer
  "A box for a comment: a text area with Comment and Cancel. Original: the
  comment editor (data-wc comment-editor)."
  [{:keys [user-id placeholder initial-text on-send on-cancel]}]
  (r/with-let [draft-id (random-uuid)
               _ (swap! flow/app-db (fn [db] (assoc-in (input/make-draft db draft-id initial-text) [:editor.core.views.input/drafts draft-id :data :placeholder] placeholder)))]
    (let [draft (<sub :editor.core.views.input/draft draft-id)
          text (input/draft-text @flow/app-db draft-id)]
    [:div {:class "us-095ad1d2 us-4a125309"}
     [avatar user-id]
     [:div {:class "us-687a0a88 us-8a5ccbd4"}
      [:div {:class "us-4bff2973 us-095ad1d2 us-4c8942f4" :data-wc "comment-editor"}
       [:div {:class "us-44a0e978" :style {:cursor "text" "--ideal-text-width" "100%"}}
        [:div {:class "us-4bff2973 us-44a0e978"}
         [:div {:class "us-44a0e978 us-18555913 us-65cc9983 us-6af6dbd8 us-f91108c3 us-1d98c6ac us-e53ffa56 us-bf33847e us-70ba5c6d us-193fa91d us-d9b55880"
                :on-key-down (fn [^js e]
                               (.stopPropagation e)
                               (when (= "Escape" (.-key e)) (on-cancel)))}
          (when draft [editor-views/comment-editor-view {:file-id nil} draft])]]]
       [:div {:class "us-095ad1d2 us-c90fa100"}
        [:button {:class "us-14519753 us-a26e0000 us-34abd5e5 us-fb8b7ae6 us-1c68eee1 us-4d52580f us-3cab86ec us-ee7f8558"
                  :type "button" :data-wc "comment-save-button" :disabled (str/blank? text)
                  :on-click #(on-send (input/draft-text @flow/app-db draft-id))} "Comment"]
        [:button {:class "us-c12b5c7e us-a26e0000 us-34abd5e5 us-fb8b7ae6 us-1c68eee1 us-4d52580f us-3cab86ec us-ee7f8558"
                  :type "button" :on-click on-cancel} "Cancel"]]]]])
    (finally (swap! flow/app-db input/drop-draft draft-id))))

(defn comment-row
  "One comment of a thread. Original: the comment container (data-crid)."
  [vk c root? resolved? editing?]
  (r/with-let [menu-open? (r/atom false)]
    (let [{:keys [user-id content published]} (:data c)
          id (:item-id c)
          name (or (some-> (<sub :account.avatar.state/user-avatar user-id) :name) "Local user")]
      [:div {:class "comment us-095ad1d2 us-12408bdf" :data-wc "comment-container" :data-crid (str id) :tab-index 0}
       [avatar user-id]
       [:div {:class "us-687a0a88 us-8a5ccbd4 us-4bff2973"}
        [:div {:class "us-095ad1d2 us-553c9dd1 us-306df279 us-18c54492 us-55dfc0f6"}
         [:div {:class "us-687a0a88 us-095ad1d2 us-013d0d63 us-1c68eee1 us-0c22c8ff us-14d2eb58"}
          [:span {:class "us-3cab86ec us-5320e4c5 us-14d2eb58 us-af45ab3d"} name]
          [:time {:class "us-5320e4c5" :title (some-> published .toString)} (ago published)]]
         [:div {:class "us-095ad1d2 us-4f63e36b"}
          (when root?
            (if resolved?
              [:button {:class "us-c12b5c7e us-8ef96408 us-0ac7f555 us-7275de58 us-2166b37c" :type "button" :aria-label "Re-Open comment"
                        :on-click #(flow/dispatch ::state/reopen id)} "Re-Open"]
              [:button {:class "us-089367ae us-013d0d63 us-87e7337f us-9f31f3bc us-a29ad855 us-2166b37c" :aria-label "Resolve"
                        :title "Resolve" :on-click #(flow/dispatch ::state/resolve id)}
               [icon/icon {:icon :comment-resolve-20}]]))
          [:div {:class "us-095ad1d2" :style {:position "relative"}}
           [:button {:class "us-089367ae us-0ac7f555 us-2166b37c us-013d0d63 us-87e7337f" :aria-label "More" :aria-haspopup "menu"
                     :on-click #(swap! menu-open? not)}
            [icon/icon {:icon :more-20}]]
           (when @menu-open?
             [:div {:class "us-b714648c us-3a729614 us-ff34a5d8 us-601513f5 us-d5509e48 us-c54f19f1 us-6f043981"
                    :style {"--shortcut-bg-color" "var(--us-bg-shortcut-elevated-d8f0b109)" "--shortcut-color" "var(--us-fg-base-elevated-88b39708)"
                            :position "absolute" :right 0 :top 28 :z-index 5}}
              [menu/menu-item {:icon :pen-outline-20 :title "Edit" :container* :button :container-props {:type :button}
                               :on-click (fn [] (reset! menu-open? false) (flow/dispatch ::state/start-edit id))}]
              [menu/menu-item {:icon :delete-outline-20 :title "Delete" :danger? true :container* :button :container-props {:type :button}
                               :on-click (fn [] (reset! menu-open? false) (flow/dispatch ::state/delete vk id))}]])]]]
        (if editing?
          [composer {:user-id user-id :initial-text (state/content->text content)
                     :on-send #(flow/dispatch ::state/edit id %) :on-cancel #(flow/dispatch ::state/cancel)}]
          [:div {:class "us-6af6dbd8 us-f91108c3 us-bf33847e us-ad2f9a1c us-9506cca6"}
           [:div {:data-wc "readonly-container" :style {:cursor "text"}}
            (for [[i [_ & nodes]] (map-indexed vector content)]
              ^{:key i} [:p {:style (merge text-style {:margin 0 :min-height 22 :white-space "pre-wrap"})}
                         (apply str (filter string? nodes))])]])]])))

(defn- shell [x y & children]
  (into [:div {:class "us-29a0b051 us-3b218c0c us-6dcb5fee us-25f16f4b us-702cc24b"
               :style {:left x :top y :width 400 :transition "opacity 100ms"}
               :on-mouse-down #(.stopPropagation %)}
         [:div {:aria-hidden true :class "us-29a0b051" :style {:height 11 :width 11 :left 0 :top 22}}
          [:div {:class "us-921d9c17 us-82dece87"
                 :style {:background "oklch(0.33 0.029558 248)" :height 11 :width 11
                         :transform "translate(-50%, -50%) rotate(45deg) rotate(90deg)"}}]]]
        children))

(defn popover
  "The box of the open thread, or of a first comment being written, beside the
  object's badge. Original: X_h."
  [vk]
  (when-let [{:keys [object-id thread-id reply? editing] free-pos :pos} (<sub ::state/open)]
    (let [object (when object-id (<sub ::state/object (:file-id vk) object-id))
          root (when thread-id (<sub ::state/object (:file-id vk) thread-id))
          {:keys [x y]} (anchor object (if root (:data root) {:pos free-pos}))
          pos (when (and x y) (<sub ::viewport/board->viewport-rect vk {:x x :y y :width 0 :height 0}))
          user-id (<sub :account.state.user/user-id)]
      (when pos
        (let [replies (when root (<sub ::state/replies vk thread-id))
              resolved? (and root (state/resolved? root))]
          ^{:key (str object-id thread-id)}
          [shell (+ (:x pos) 30.5) (- (:y pos) 22)
           (if-not root
             [:div {:class "us-ccf30e89"}
              [composer {:user-id user-id :placeholder "Add a comment…"
                         :on-send #(flow/dispatch ::state/send vk %) :on-cancel #(flow/dispatch ::state/close)}]]
             [:div {:class "us-0e086297 us-82a4c39c"}
              [:div {:class "us-4bff2973"} [comment-row vk root true resolved? (= editing (:item-id root))]]
              (when (seq replies)
                [:<>
                 [:hr {:aria-hidden true :class "us-2f32db7d us-0874e10e us-0fa42ad8"}]
                 [:div {:class "us-095ad1d2 us-8153fe30 us-5c8c63af us-306df279 us-bd529c54" :style {:flex-direction "column"}}
                  (for [c replies]
                    ^{:key (:item-id c)} [comment-row vk c false resolved? (= editing (:item-id c))])]])
              (when-not resolved?
                (if reply?
                  [composer {:user-id user-id :placeholder "Reply…"
                             :on-send #(flow/dispatch ::state/send vk %) :on-cancel #(flow/dispatch ::state/cancel)}]
                  [:div {:class "us-095ad1d2 us-4a125309"}
                   [avatar user-id]
                   [:div {:class "us-687a0a88 us-8a5ccbd4"}
                    [:button {:class "us-65cc9983 us-6af6dbd8 us-6de7c6ef us-034b54e1 us-a7f9494e us-3cadfafb us-4286499f us-968353c9 us-1960f77e us-b4f60402"
                              :on-click #(flow/dispatch ::state/start-reply)} "Reply…"]]]))])])))))
