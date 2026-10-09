(ns board.comment.box
  "The comment badges and the comment box. Original: Y_h/H_h (badges) and
  X_h (the box beside a badge).
  A badge shows the comments of its thread the user hasn't read as a number,
  or a check once resolved, or a pen while a reply is written. Clusters of
  badges are in board.comment.views.
  The box is written with the comment editor of board.editor.views over a
  draft of the comment's own content. It sits at fixed offsets from its badge
  (X_h's wrapper U_h sets left/top only) and doesn't flip at the screen
  edge; focusing a comment pans the board to it (board.comment.state/focus-comment)."
  (:require ["/emoji/emoji_mart.js" :as emoji-mart]
            [account.avatar.state]
            [common.comment.state.crud]
            [common.ago :as ago]
            [common.comment.state.read-cursor]
            [common.comment.state.recipients :as recipients]
            [editor.core.state.focus]
            [board.editor.views :as editor-views]
            [editor.core.views.input :as input]
            [account.state.user]
            [board.comment.model :as model]
            [board.comment.state :as state]
            [board.text.layout]
            [board.viewport.state :as viewport]
            [clojure.string :as str]
            [common.comment.state.reactions :as reactions]
            [common.reactions.state :as emoji-state]
            [common.reactions.state.emoji]
            [common.icon :as icon]
            [common.menu :as menu]
            [items.model]
            [items.state]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn initial [user-id]
  (or (some-> (<sub :account.avatar.state/service-avatar user-id) :initials) "L"))

(def anchor
  "Where a thread's badge sits on the board. Original: O5b."
  state/anchor)

(defn badge-at
  "A badge centered at `at` showing `initial`, with a status mark (:check, :pen
  or [:count n]). It lights up while the pointer is on it."
  [_at _zoom _initial _status _opts]
  (r/with-let [hover? (r/atom false)]
    (fn [{:keys [x y]} zoom initial status {:keys [on-click key active?]}]
      (let [cx* x
            cy* y
            k #(/ % zoom)
            opacity (if (or active? @hover?) 1 0.5)]
        [:g (cond-> {:class (cx (css :cursor :pointer) "us-9174a1b2")
                     :style {:filter (str "url(\"#badge-shadow-" (if @hover? "hover" "resting") "\")")}
                     :on-mouse-enter #(reset! hover? true) :on-mouse-leave #(reset! hover? false)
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
         (if (vector? status)
           [:text {:x (+ cx* (k 14.25)) :y (+ cy* (k 14.25) (k 3.9)) :fill "#FFFFFF" :font-size (k 10.45) :font-weight 500
                   :text-anchor "middle" :data-wc "comment-unread-count"}
            (second status)]
           [:svg {:x (+ cx* (k 10.25)) :y (+ cy* (k 10.25)) :width (k 9) :height (k 9) :overflow "visible"}
            [icon/icon {:icon (if (= status :pen) :pen-outline-12 :check-12) :width (k 9) :height (k 9) :color "#FFFFFF"}]])])]]))))

(defn badge-for
  "A thread's badge at `at`, its anchor when nil (a cluster that is open puts
  its threads' badges in a column). Original: H_h."
  [vk root zoom at-override]
  (let [object (<sub ::state/object (:file-id vk) (get-in root [:data :attached-to-id]))
        at (or at-override (anchor object (:data root)))]
    (when at
      (let [open (<sub ::state/open)
            resolved? (state/resolved? root)
            composing? (and (= (:item-id root) (:thread-id open)) (or (:reply? open) (:editing open)))
            unread (if (= (:item-id root) (:thread-id open)) 0 (<sub ::state/unread-count vk (:item-id root)))
            status (cond resolved? :check composing? :pen (pos? unread) [:count unread])]
        [badge-at at zoom (initial (get-in root [:data :user-id])) status
         {:active? (= (:item-id root) (:thread-id open))
          :on-click (fn [^js e]
                      (.stopPropagation e)
                      (if (= (:item-id root) (:thread-id open))
                        (flow/dispatch ::state/close)
                        (flow/dispatch ::state/open-thread (:item-id root))))}]))))

(defn badge
  "A thread's badge at its anchor. Original: H_h."
  [vk root zoom]
  [badge-for vk root zoom nil])

(defn pending-badge
  "The badge of a first comment being written, with its pen. Original: Y_h."
  [vk zoom]
  (let [{:keys [object-id thread-id pos]} (<sub ::state/open)]
    (when-not thread-id
      (let [object (when object-id (<sub ::state/object (:file-id vk) object-id))
            at (anchor object {:pos pos :attached-to-id object-id})]
        (when at
          [badge-at at zoom (initial (<sub :account.state.user/user-id)) :pen {:active? true}])))))

(defn avatar [user-id]
  [:span {:class "us-697757cf us-2f32db7d us-9bf275d2 us-cdd54229 us-cd29fd7d"}
   [:span {:class "us-4bff2973 us-095ad1d2 us-53606eab us-18c54492 us-4a6deca1 us-d2af444c us-a3eef560"}
    [:span {:class "avatar-color-circle us-29a0b051 us-697757cf us-2c0f3c06 us-a7b331c0 us-4f9e728c us-4275dd15 us-638377f9 us-14d2eb58"
            :style {:background-color "oklch(0.85 0.019119 248)"}}]
    [:span {:class "us-4bff2973 us-3a7d77d5 us-16a2eb64 us-51e6b99c us-3cab86ec us-438d3d57"} (initial user-id)]]])

;; The text takes the color of its row (the box's, or the doc page's).
(def ^:private text-style
  {:font-family "Dinsical, system-ui, sans-serif" :font-size 16 :line-height "22px"})

(defn- draft-value
  "What a draft says: its text, or its blocks when it has a block that is
  not a plain paragraph (a quote, or marks such as a mention's [:ref …]),
  keeping each block's content."
  [db id]
  (let [blocks (sort-by (comp str :idx val) (get-in db [:editor.core.views.input/drafts id :data :content]))]
    (if (every? #(and (= :p (:tag (val %))) (nil? (:quote-level (val %))) (every? string? (:content (val %)))) blocks)
      (input/draft-text db id)
      (mapv (fn [[_ {:keys [tag quote-level content]}]]
              (cond-> [tag]
                quote-level (conj {:quote-level quote-level})
                true (into (remove #(and (string? %) (empty? %)) content))))
            blocks))))

(defn- save!
  "Saves a comment written in the box: the editor lets go of the focus, then
  the comment is saved. Original: the comment editor's save."
  [vk text]
  (flow/dispatch :editor.core.state.focus/clear-focus)
  (flow/dispatch :editor.core.state.focus/set-dom-focus nil false)
  (flow/dispatch :common.comment.state.crud/save-comment vk text))

(defn- notified-footer
  "Who the comment will tell, under the editor, once the server has said.
  Original: XSh."
  []
  (when-let [recipients (let [{:keys [thread-id object-id]} (<sub ::state/open)]
                          (<sub :common.comment.state.recipients/recipients (or thread-id object-id)))]
    (let [me (<sub :account.state.user/user-id)
          ids (model/notified recipients me nil)
          names (keep #(not-empty (some-> (<sub :account.avatar.state/service-avatar %) :name)) ids)]
      [:div {:class "us-5320e4c5" :data-wc "comment-notified"
             :style {:font-size 12 :line-height "16px" :margin-top 8 :overflow "hidden" :text-overflow "ellipsis" :white-space "nowrap"}}
       (model/notified-text names (count ids))])))

(defn composer
  "A box for a comment: a text area with Comment and Cancel. Original: the
  comment editor (data-wc comment-editor). `quote` is text it starts with,
  quoted. With :light? it is on the doc page's light ground, not in the dark
  box of a board's thread."
  [{:keys [user-id placeholder initial-text on-send on-cancel quote light?]}]
  (r/with-let [draft-id (random-uuid)
               _ (swap! flow/app-db
                        (fn [db]
                          (cond-> (assoc-in (input/make-draft db draft-id initial-text) [:editor.core.views.input/drafts draft-id :data :placeholder] placeholder)
                            quote (assoc-in [:editor.core.views.input/drafts draft-id :data :content]
                                            (assoc {} (random-uuid) {:tag :p :idx "1" :quote-level 1 :content [quote]}
                                                   (random-uuid) {:tag :p :idx "2" :content []})))))]
    (let [draft (<sub :editor.core.views.input/draft draft-id)
          text (input/draft-text @flow/app-db draft-id)]
    [:div {:class "us-095ad1d2 us-4a125309"}
     [avatar user-id]
     [:div {:class "us-687a0a88 us-8a5ccbd4"}
      [:div {:class "us-4bff2973 us-095ad1d2 us-4c8942f4" :data-wc "comment-editor"}
       [:div {:class "us-44a0e978" :style {:cursor "text" "--ideal-text-width" "100%"}}
        [:div {:class "us-4bff2973 us-44a0e978"}
         [:div {:class (str "us-44a0e978 us-18555913 us-65cc9983 us-6af6dbd8 us-f91108c3 us-1d98c6ac "
                            (if light? "us-8cfe309c us-68b53c54" "us-e53ffa56 us-bf33847e")
                            " us-70ba5c6d us-193fa91d us-d9b55880")
                :on-key-down (fn [^js e]
                               (.stopPropagation e)
                               (when (= "Escape" (.-key e)) (on-cancel)))}
          ;; On a doc the editor takes the page's colors (comments-light), in a board's box the box's.
          (when draft [editor-views/comment-editor-view (cond-> {:file-id nil} light? (assoc :theme :pages)) draft])]]]
       [notified-footer]
       [:div {:class "us-095ad1d2 us-c90fa100"}
        [:button {:class (str (if light? "us-cdfccf9e" "us-14519753") " us-a26e0000 us-34abd5e5 us-fb8b7ae6 us-1c68eee1 us-4d52580f us-3cab86ec us-ee7f8558")
                  :type "button" :data-wc "comment-save-button" :disabled (str/blank? text)
                  :on-click #(on-send (draft-value @flow/app-db draft-id))} "Comment"]
        [:button {:class (str (if light? "us-f5d64737" "us-c12b5c7e") " us-a26e0000 us-34abd5e5 us-fb8b7ae6 us-1c68eee1 us-4d52580f us-3cab86ec us-ee7f8558")
                  :type "button" :on-click on-cancel} "Cancel"]]]]])
    (finally (swap! flow/app-db input/drop-draft draft-id))))

;; The open emoji picker: {:comment-id c :rect the add button's rect}.
(defonce ^:private picker (r/atom nil))
(defonce ^:private tip (r/atom nil))

(def ^:private emoji-font {:font-family "\"Apple Color Emoji\", \"Segoe UI Emoji\", \"Noto Color Emoji\", sans-serif"})

(def ^:private emoji-data-url "/s/data/emoji/emoji_51a60f2eb79a31b4b0c35bdfa598fca0.json")

;; emoji-mart's data, fetched once as the plain JS object the picker takes.
(defonce ^:private emoji-data (r/atom nil))

(defn- load-emoji-data! []
  (when-not @emoji-data
    (reset! emoji-data :loading)
    (-> (js/fetch emoji-data-url)
        (.then (fn [^js res] (.json res)))
        (.then (fn [data] (reset! emoji-data data)))
        (.catch (fn [_] (reset! emoji-data nil))))))

(defn- mount-picker!
  "Puts emoji-mart's picker (as the original does: dark, preview on top, a
  sticky search, native emojis) into `el`."
  [^js el data pick]
  (when (and el data (zero? (.-childElementCount el)))
    (let [;; The workspace's custom emojis, as the Custom category (original: xpd's init with vpd).
          custom (flow/sub @flow/app-db :common.reactions.state.emoji/custom-category)
          options #js {:data data :theme "dark" :set "native" :autoFocus true
                       :skin (flow/sub @flow/app-db :common.reactions.state.emoji/skin-tone)
                       :onSkinToneChange (fn [skin] (flow/dispatch :common.reactions.state.emoji/set-skin-tone skin))
                       :onEmojiSelect (fn [^js e] (pick (or (.-native e) (.-id e))))}
          _ (when (seq custom) (set! (.-custom options) (clj->js custom)))
          picker (emoji-mart/Picker. options)]
      (.setAttribute picker "class" "us-637ca093 us-91b9f439")
      ;; The panel's slate instead of emoji-mart's dark grey.
      (.setProperty (.-style picker) "--rgb-background" "75, 92, 107")
      (.setProperty (.-style picker) "--rgb-input" "56, 73, 87")
      (.appendChild el picker))))

(defn- emoji-picker
  "The emoji picker of the comment `comment-id`, below its add button.
  Original: emoji-mart's em-emoji-picker in a menu."
  []
  (when-let [{:keys [rect comment-id]} @picker]
    (load-emoji-data!)
    (let [pick (fn [e]
                 (reset! picker nil)
                 (flow/dispatch :common.comment.state.reactions/add-reaction comment-id e))
          data @emoji-data]
      [:<>
       [:div {:style {:position "fixed" :inset 0 :z-index 9998}
              :on-mouse-down (fn [^js e] (.stopPropagation e) (reset! picker nil))}]
       [:div {:role "menu" :id "emoji-picker" :on-mouse-down #(.stopPropagation %) :on-key-down #(.stopPropagation %)
              :aria-labelledby (str "add-reaction-button-" comment-id)
              :class "us-e3b9d6d2 us-25f16f4b us-14d2eb58 us-cb974c54"
              :style {:position "fixed" :left (- (+ (:x rect) (/ (:width rect) 2)) 165.5) :top (+ (:y rect) (:height rect) 8)
                      :background-color "var(--background,oklch(33% 0.029558 248))" :z-index 9999}}
        ^{:key (count (flow/sub @flow/app-db :common.reactions.state/custom-emojis))}
        [:div {:ref (fn [el] (when (object? data) (mount-picker! el data pick)))}]]])))

(defn- comment-link [vk id]
  (let [board (flow/sub @flow/app-db :items.state/item (:file-id vk))
        slug (items.model/item-slug board)
        short (items.model/short-id id)
        words (when (and slug (> (count slug) (inc (count (items.model/short-id (:item-id board))))))
                (subs slug 0 (- (count slug) (inc (count (items.model/short-id (:item-id board)))))))]
    (str (.-origin js/location) "/" (when (seq words) (str words "-")) "comment-" short)))

(defn- node->hiccup
  "A node of comment content: text, or an element with marks: a mention
  ([:ref {:user-id id} \"@Name\"]) shows as a chip, [:b], [:i], [:code] and
  links as themselves."
  [node]
  (if (and (vector? node) (keyword? (first node)))
    (let [[tag & more] node
          attrs (when (map? (first more)) (first more))
          children (map-indexed (fn [i n] ^{:key i} [node->hiccup n]) (if attrs (rest more) more))]
      (case tag
        :ref (into [:span {:data-wc "mention" :data-user-id (some-> (:user-id attrs) str) :data-team-id (some-> (:team-id attrs) str)
                           :style {:color "var(--us-fg-ref-rest-elevated-52095a08)" :font-weight 500}}]
                   children)
        :b (into [:strong] children)
        :i (into [:em] children)
        :code (into [:code {:style {:font-family "monospace"}}] children)
        :a (into [:a {:href (:href attrs) :target "_blank" :rel "noopener noreferrer" :style {:color "var(--us-fg-accent-blue-elevated-1bfd74b1)"}}] children)
        (into [:<>] children)))
    node))

(defn- content-block [i [tag & nodes]]
  (let [quoted? (or (= :block-quote tag) (some #(and (map? %) (:quote-level %)) nodes))
        children (map-indexed (fn [j n] ^{:key j} [node->hiccup n]) (remove map? nodes))]
    (if quoted?
      (into [:blockquote {:key i :style (merge text-style {:margin 0 :padding-left 8 :min-height 22 :white-space "pre-wrap"
                                                           :border-left "3px solid var(--us-bg-quote-1-elevated-42ea0d2f)"})}]
            children)
      (into [:p {:key i :style (merge text-style {:margin 0 :min-height 22 :white-space "pre-wrap"})}] children))))

(defn comment-row
  "One comment of a thread. Original: the comment container (data-crid).
  `light?`: on the doc page's light ground."
  [vk c root? resolved? editing? & [light?]]
  (r/with-let [menu-open? (r/atom false)
               hover? (r/atom false)
               copied? (r/atom false)]
    (let [{:keys [user-id content published]} (:data c)
          id (:item-id c)
          me (<sub :account.state.user/user-id)
          picker-here? (= id (:comment-id @picker))
          reactions (reactions/reactions c me)
          name (or (not-empty (some-> (<sub :account.avatar.state/service-avatar user-id) :name)) "Local user")]
      [:div {:class "comment us-095ad1d2 us-12408bdf" :data-wc "comment-container" :data-crid (str id) :tab-index 0
             :on-mouse-enter #(reset! hover? true) :on-mouse-leave #(reset! hover? false)}
       [avatar user-id]
       [:div {:class "us-687a0a88 us-8a5ccbd4 us-4bff2973"}
        [:div {:class "us-095ad1d2 us-553c9dd1 us-306df279 us-18c54492 us-55dfc0f6"}
         [:div {:class "us-687a0a88 us-095ad1d2 us-013d0d63 us-1c68eee1 us-0c22c8ff us-14d2eb58"}
          [:span {:class (str "us-3cab86ec us-5320e4c5 us-14d2eb58 us-af45ab3d" (when light? " us-68b53c54"))} name]
          [:time {:class (str "us-5320e4c5" (when light? " us-41de6933")) :title (some-> published .toString)} (ago/ago published)]]
         [:div {:class "us-095ad1d2 us-4f63e36b"}
          (when (or @hover? picker-here? @menu-open?)
            [:div {:class "us-095ad1d2 us-4bff2973"}
             [:button {:aria-expanded (boolean picker-here?) :aria-description "Add reaction..." :aria-label "Add emoji reaction"
                       :aria-haspopup "menu" :id (str "add-reaction-button-" id)
                       :on-mouse-enter (fn [^js e]
                                         (let [r (.getBoundingClientRect (.-currentTarget e))]
                                           (reset! tip {:x (+ (.-left r) (/ (.-width r) 2)) :y (.-top r)})))
                       :on-mouse-leave #(reset! tip nil)
                       :class (str "us-089367ae us-5f796b66 us-2166b37c us-f24a24a4 us-5d95e691 us-31dca1a2 us-f9dcf407 " (if light? "us-41de6933 us-b5adf7fe" "us-013d0d63 us-87e7337f"))
                       :on-click (fn [^js e]
                                   (let [r (.getBoundingClientRect (.-currentTarget e))]
                                     (flow/dispatch :common.reactions.state/fetch-custom-emojis)
                                     (flow/dispatch :common.reactions.state.emoji/load-emojis)

                                     (reset! picker {:comment-id id :rect {:x (.-left r) :y (.-top r) :width (.-width r) :height (.-height r)}})))}
              [icon/icon {:icon :smiley-20}]]])
          (when root?
            (if resolved?
              [:button {:class "us-c12b5c7e us-8ef96408 us-0ac7f555 us-7275de58 us-2166b37c" :type "button" :aria-label "Re-Open comment"
                        :on-click #(flow/dispatch ::state/reopen id)} "Re-Open"]
              [:button {:class (str "us-089367ae " (if light? "us-41de6933 us-b5adf7fe" "us-013d0d63 us-87e7337f") " us-9f31f3bc us-a29ad855 us-2166b37c") :aria-label "Resolve"
                        :title "Resolve" :on-click #(flow/dispatch :common.comment.state.crud/resolve-comment id)}
               [icon/icon {:icon :comment-resolve-20}]]))
          [:div {:class "us-095ad1d2" :style {:position "relative"}}
           [:button {:class (str "us-089367ae us-0ac7f555 us-2166b37c " (if light? "us-41de6933 us-b5adf7fe" "us-013d0d63 us-87e7337f")) :aria-label "More" :aria-haspopup "menu"
                     :on-click #(swap! menu-open? not)}
            [icon/icon {:icon :more-20}]]
           (when @menu-open?
             [:div {:role "menu" :class "us-b714648c us-3a729614 us-ff34a5d8 us-601513f5 us-d5509e48 us-386e09a7 us-c54f19f1"
                    :style {"--shortcut-bg-color" "var(--us-bg-shortcut-elevated-d8f0b109)" "--shortcut-color" "var(--us-fg-base-elevated-88b39708)"}}
              [menu/menu-item {:icon :link-20 :title (if @copied? "Link copied" "Copy link") :container* :button :container-props {:type :button :role "menuitem"}
                               :on-click (fn []
                                           (some-> js/navigator .-clipboard (.writeText (comment-link vk id)))
                                           (reset! copied? true)
                                           (js/setTimeout #(do (reset! copied? false) (reset! menu-open? false)) 800))}]
              [menu/menu-item {:icon :text-blockquote-20 :title "Quote reply" :container* :button :container-props {:type :button :role "menuitem"}
                               :on-click (fn [] (reset! menu-open? false) (flow/dispatch :common.comment.state.read-cursor/set-read-cursor (:file-id vk) (if root? id (get-in c [:data :attached-to-id])))
                                            (flow/dispatch :common.comment.state.crud/add-comment-with-props id))}]
              [menu/menu-item {:icon :pen-outline-20 :title "Edit" :container* :button :container-props {:type :button :role "menuitem"}
                               :on-click (fn [] (reset! menu-open? false) (flow/dispatch ::state/start-edit id))}]
              [menu/menu-item {:icon :delete-outline-20 :title "Delete" :danger? true :container* :button :container-props {:type :button :role "menuitem"}
                               :on-click (fn [] (reset! menu-open? false) (flow/dispatch ::state/delete vk id))}]])]]]
        (if editing?
          [composer {:user-id user-id :initial-text (state/content->text content) :light? light?
                     :on-send #(flow/dispatch ::state/edit id %) :on-cancel #(flow/dispatch ::state/cancel)}]
          [:<>
           [:div {:class (str "us-6af6dbd8 us-f91108c3 " (if light? "us-68b53c54" "us-bf33847e") " us-ad2f9a1c us-9506cca6")}
            [:div {:data-wc "readonly-container" :style {:cursor "text"}}
             (map-indexed content-block content)]]
           (when (and (empty? reactions) (or @hover? picker-here?))
             [:div {:style {:height 13}}])
           (when (seq reactions)
             ;; Custom emoji reactions show the workspace's pictures.
             (when (some (comp emoji-state/custom-emoji-id? first) reactions)
               (js/setTimeout #(flow/dispatch :common.reactions.state/fetch-custom-emojis) 0))
             [:div {:style {:display "flex" :gap 4 :margin-top 8 :margin-bottom 4 :flex-wrap "wrap"}}
              (for [[emoji n mine?] reactions]
                ^{:key emoji}
                [:button {:type "button"
                          :on-click #(flow/dispatch (if mine? :common.comment.state.reactions/remove-reaction :common.comment.state.reactions/add-reaction) id emoji)
                          :style (merge emoji-font {:height 24 :padding "0 6px" :border-radius 3 :background "transparent" :cursor "pointer"
                                                    :border (str "1px solid " (if mine? "var(--us-border-comment-accent-c14a0f97, oklch(51% 0.255129 301))" "var(--us-border-subtle-elevated-93bac843)"))
                                                    :color "inherit" :font-size 14 :display "flex" :align-items "center" :gap 6})}
                 (if (emoji-state/custom-emoji-id? emoji)
                   (let [custom (flow/sub @flow/app-db :common.reactions.state/custom-emoji emoji)]
                     [:img {:src (or (:url custom) "/s/images/missing-emoji_e30910d1cd0a504aa42860fc7eac594e.svg")
                            :alt (str ":" (or (:name custom) "emoji") ":") :title (some->> (:name custom) (str ":"))
                            :style {:width 16 :height 16 :object-fit "contain"}}])
                   emoji)
                 [:span {:style {:font-size 12 :font-family "Dinsical, system-ui, sans-serif"}} n]])])])]
       (when (and @tip @hover? (not picker-here?))
         [:div {:style {:position "fixed" :left (:x @tip) :top (- (:y @tip) 36) :transform "translateX(-50%)" :z-index 9999
                        :padding "4px 8px" :border-radius 3 :background "oklch(0.2 0.03 248)" :color "#FFFFFF" :font-size 12
                        :line-height "16px" :white-space "nowrap" :pointer-events "none"}}
          "Add reaction..."])
       (when picker-here? [emoji-picker])])))

(defn shell
  "The frame of a thread box, at `x` `y` of its container, with its pointer."
  [x y & children]
  (into [:div {:class "us-29a0b051 us-3b218c0c us-6dcb5fee us-25f16f4b us-702cc24b"
               :style {:left x :top y :width 400 :transition "opacity 100ms"}
               :on-mouse-down #(.stopPropagation %)}
         [:div {:aria-hidden true :class "us-29a0b051" :style {:height 11 :width 11 :left 0 :top 22}}
          [:div {:class "us-921d9c17 us-82dece87"
                 :style {:background "oklch(0.33 0.029558 248)" :height 11 :width 11
                         :transform "translate(-50%, -50%) rotate(45deg) rotate(90deg)"}}]]]
        children))

(defn thread-content
  "What the box holds: the thread of the open comment (its comments, and the
  reply box), or the box of a first comment being written. `on-cancel` runs
  when a first comment is given up (by default the box closes). Original: the
  body of X_h, which the doc page's boxes share."
  [vk {:keys [thread-id reply? editing] :as open} & [{:keys [placeholder on-cancel]}]]
  (let [root (when thread-id (<sub ::state/object (:file-id vk) thread-id))
        user-id (<sub :account.state.user/user-id)
        replies (when root (<sub ::state/replies vk thread-id))
        resolved? (and root (state/resolved? root))]
    (if-not root
      [:div {:class "us-ccf30e89"}
       [composer {:user-id user-id :placeholder (or placeholder "Add a comment…")
                  :on-send #(save! vk %) :on-cancel (or on-cancel #(flow/dispatch ::state/close))}]]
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
           [composer {:user-id user-id :placeholder "Reply…" :quote (:quote open)
                      :on-send #(save! vk %) :on-cancel #(flow/dispatch ::state/cancel)}]
           [:div {:class "us-095ad1d2 us-4a125309"}
            [avatar user-id]
            [:div {:class "us-687a0a88 us-8a5ccbd4"}
             [:button {:class "us-65cc9983 us-6af6dbd8 us-6de7c6ef us-034b54e1 us-a7f9494e us-3cadfafb us-4286499f us-968353c9 us-1960f77e us-b4f60402"
                       :on-click #(flow/dispatch ::state/start-reply)} "Reply…"]]]))])))

(defn popover
  "The box of the open thread, or of a first comment being written, beside the
  object's badge. Original: X_h."
  [vk]
  (when-let [{:keys [object-id thread-id] free-pos :pos :as open} (<sub ::state/open)]
    (let [object (when object-id (<sub ::state/object (:file-id vk) object-id))
          root (when thread-id (<sub ::state/object (:file-id vk) thread-id))
          {:keys [x y]} (anchor object (if root (:data root) {:pos free-pos :attached-to-id object-id}))
          pos (when (and x y) (<sub ::viewport/board->viewport-rect vk {:x x :y y :width 0 :height 0}))]
      (when pos
        ^{:key (str object-id thread-id)}
        [shell (+ (:x pos) 30.5) (- (:y pos) 22)
         [thread-content vk open]]))))
