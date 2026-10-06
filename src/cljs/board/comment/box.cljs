(ns board.comment.box
  "The comment badges and the comment box. Original: Y_h/H_h (badges) and
  X_h (the box beside a badge).
  TODO(port): clusters of badges (S_h), the rich text editor in the box (it
  uses a plain text area here, as the editor is bound to board objects),
  emoji reactions, quoting and copying links, and flipping the box at the
  screen edge."
  (:require [account.avatar.state]
            [common.comment.state.crud]
            [editor.core.state.focus]
            [board.editor.views :as editor-views]
            [editor.core.views.input :as input]
            [account.state.user]
            [board.comment.state :as state]
            [board.text.layout :as layout]
            [board.viewport.state :as viewport]
            [clojure.string :as str]
            [common.comment.state.reactions :as reactions]
            [common.reactions.state]
            [common.reactions.state.emoji]
            [common.icon :as icon]
            [common.menu :as menu]
            [items.model]
            [items.state]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- initial [user-id]
  (or (some-> (<sub :account.avatar.state/service-avatar user-id) :initials) "L"))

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

(defn- draft-value
  "What a draft says: its text, or its blocks when it has a block that is
  not a paragraph (a quote)."
  [db id]
  (let [blocks (sort-by (comp str :idx val) (get-in db [:editor.core.views.input/drafts id :data :content]))]
    (if (every? #(and (= :p (:tag (val %))) (nil? (:quote-level (val %)))) blocks)
      (input/draft-text db id)
      (mapv (fn [[_ {:keys [tag quote-level] :as b}]]
              (let [text (layout/block-text b)]
                (cond-> [tag]
                  quote-level (conj {:quote-level quote-level})
                  (seq text) (conj text))))
            blocks))))

(defn- save!
  "Saves a comment written in the box: the editor lets go of the focus, then
  the comment is saved. Original: the comment editor's save."
  [vk text]
  (flow/dispatch :editor.core.state.focus/clear-focus)
  (flow/dispatch :editor.core.state.focus/set-dom-focus nil false)
  (flow/dispatch :common.comment.state.crud/save-comment vk text))

(defn composer
  "A box for a comment: a text area with Comment and Cancel. Original: the
  comment editor (data-wc comment-editor). `quote` is text it starts with,
  quoted."
  [{:keys [user-id placeholder initial-text on-send on-cancel quote]}]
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
         [:div {:class "us-44a0e978 us-18555913 us-65cc9983 us-6af6dbd8 us-f91108c3 us-1d98c6ac us-e53ffa56 us-bf33847e us-70ba5c6d us-193fa91d us-d9b55880"
                :on-key-down (fn [^js e]
                               (.stopPropagation e)
                               (when (= "Escape" (.-key e)) (on-cancel)))}
          (when draft [editor-views/comment-editor-view {:file-id nil} draft])]]]
       [:div {:class "us-095ad1d2 us-c90fa100"}
        [:button {:class "us-14519753 us-a26e0000 us-34abd5e5 us-fb8b7ae6 us-1c68eee1 us-4d52580f us-3cab86ec us-ee7f8558"
                  :type "button" :data-wc "comment-save-button" :disabled (str/blank? text)
                  :on-click #(on-send (draft-value @flow/app-db draft-id))} "Comment"]
        [:button {:class "us-c12b5c7e us-a26e0000 us-34abd5e5 us-fb8b7ae6 us-1c68eee1 us-4d52580f us-3cab86ec us-ee7f8558"
                  :type "button" :on-click on-cancel} "Cancel"]]]]])
    (finally (swap! flow/app-db input/drop-draft draft-id))))

;; The open emoji picker: {:comment-id c :rect the add button's rect}.
(defonce ^:private picker (r/atom nil))
(defonce ^:private tip (r/atom nil))

(def ^:private emoji-font {:font-family "\"Apple Color Emoji\", \"Segoe UI Emoji\", \"Noto Color Emoji\", sans-serif"})

(def ^:private frequent ["👍" "😀" "😘" "😍" "😆" "😜" "😅" "😂"])

(def ^:private category-names
  {"people" "Smileys & People" "nature" "Animals & Nature" "foods" "Food & Drink" "activity" "Activity"
   "places" "Travel & Places" "objects" "Objects" "symbols" "Symbols" "flags" "Flags"})

(def ^:private tab-glyphs {"frequent" "🕒" "people" "😀" "nature" "🌿" "foods" "🍔" "activity" "⚽" "places" "✈️"
                           "objects" "💡" "symbols" "♡" "flags" "⚑"})

(def ^:private picker-css
  (str ":host{display:block;width:331px;height:316px;position:relative;color:#fff;font-family:Dinsical,system-ui,sans-serif}"
       "*{box-sizing:border-box}"
       ".emoji{font-family:'Apple Color Emoji','Segoe UI Emoji','Noto Color Emoji',sans-serif}"
       ".tabs{position:absolute;left:9.5px;top:7px;height:28px;display:flex;gap:7.2px}"
       ".tab{width:28px;height:28px;border-radius:4px;text-align:center;line-height:28px;font-size:14px;cursor:pointer;filter:grayscale(1) brightness(1.8)}"
       ".tab.on{background:oklch(51% 0.255129 301);filter:grayscale(1) brightness(3)}"
       "input{position:absolute;left:8.5px;top:42px;width:314px;height:34px;border-radius:4px;border:0;outline:0;background:rgba(0,0,0,.18);color:#fff;font-size:16px;padding-left:8px}"
       ".scroll{position:absolute;left:4.5px;top:86px;width:326px;height:188px;overflow-y:auto;overflow-x:hidden}"
       ".label{font-size:15px;color:rgba(255,255,255,.75);line-height:20px;padding:8px 4px 6px}"
       ".grid{display:flex;flex-wrap:wrap;width:320px}"
       "button{width:40px;height:30px;border:0;padding:0;background:transparent;font-size:22px;cursor:pointer;line-height:30px}"
       "[hidden]{display:none}"
       ".foot{position:absolute;left:0;top:274px;width:331px;height:42px;border-top:1px solid rgba(255,255,255,.08);background:var(--background,oklch(33% 0.029558 248));font-size:13px;line-height:40px;padding-left:8.5px;color:rgba(255,255,255,.75)}"
       ".skin{position:absolute;top:6px;width:28px;height:28px;border-radius:4px;font-size:18px;text-align:center;line-height:28px}"))

(defn- esc [s] (-> (str s) (str/replace "&" "&amp;") (str/replace "\"" "&quot;") (str/replace "<" "&lt;")))

(defn- picker-html [categories emojis]
  (let [btn (fn [e] (str "<button class=\"emoji\" data-emoji=\"" (esc (get-in e [:skins 0 :native])) "\" data-s=\""
                         (esc (str/lower-case (str/join " " (concat [(:id e) (:name e)] (:keywords e))))) "\">"
                         (get-in e [:skins 0 :native]) "</button>"))
        section (fn [id title body]
                  (str "<div class=\"sec\" id=\"sec-" id "\"><div class=\"label\">" title "</div><div class=\"grid\">" body "</div></div>"))]
    (str "<style>" picker-css "</style>"
         "<div class=\"tabs\">"
         (apply str (map-indexed (fn [i id] (str "<div class=\"tab emoji" (when (zero? i) " on") "\" data-tab=\"" id "\">" (tab-glyphs id) "</div>"))
                                 (cons "frequent" (map :id categories))))
         "</div>"
         "<input type=\"text\" placeholder=\"Search emoji\" autofocus>"
         "<div class=\"scroll\">"
         (section "frequent" "Frequently used"
                  (apply str (map #(str "<button class=\"emoji\" data-emoji=\"" % "\" data-s=\"\">" % "</button>") frequent)))
         (apply str (for [{:keys [id emojis] :as c} categories]
                      (section id (category-names id)
                               (apply str (keep (fn [eid] (some-> (get emojis (name eid)) btn)) (:emojis c))))))
         "</div>"
         "<div class=\"foot\">Default skintone"
         (apply str (map-indexed (fn [i e] (str "<div class=\"skin emoji\" style=\"left:" (+ 156 (* i 28)) "px"
                                                (when (zero? i) ";background:oklch(51% 0.255129 301)") "\">" e "</div>"))
                                 ["✋" "🖐🏻" "🖐🏼" "🖐🏽" "🖐🏾" "🖐🏿"]))
         "</div>")))

(defn- build-picker!
  "Fills the picker element's shadow root (as emoji-mart's element does)."
  [^js el categories emojis pick]
  (when (and el (nil? (.-shadowRoot el)) (seq categories))
    (let [root (.attachShadow el #js {:mode "open"})]
      (set! (.-innerHTML root) (picker-html categories emojis))
      (.addEventListener root "click"
                         (fn [^js e]
                           (if-let [b (.closest (.-target e) "[data-emoji]")]
                             (pick (.getAttribute b "data-emoji"))
                             (when-let [t (.closest (.-target e) "[data-tab]")]
                               (doseq [^js x (array-seq (.querySelectorAll root ".tab"))] (.remove (.-classList x) "on"))
                               (.add (.-classList t) "on")
                               (some-> (.getElementById root (str "sec-" (.getAttribute t "data-tab"))) (.scrollIntoView #js {:block "start"}))))))
      (.addEventListener (.querySelector root "input") "input"
                         (fn [^js e]
                           (let [q (str/lower-case (.. e -target -value))]
                             (doseq [^js sec (array-seq (.querySelectorAll root ".sec"))]
                               (let [shown (atom 0)]
                                 (doseq [^js b (array-seq (.querySelectorAll sec "button"))]
                                   (let [ok? (or (str/blank? q) (str/includes? (.getAttribute b "data-s") q))]
                                     (set! (.-hidden b) (not ok?))
                                     (when ok? (swap! shown inc))))
                                 (set! (.-hidden sec) (zero? @shown)))))))
      (.focus (.querySelector root "input")))))

(defn- emoji-picker
  "The emoji picker of the comment `comment-id`, below its add button, on the
  emoji data of the original's emoji-mart (common.reactions.state.emoji):
  search, categories and the frequently used. Original: em-emoji-picker in a
  menu."
  []
  (when-let [{:keys [rect comment-id]} @picker]
    (let [pick (fn [e]
                 (reset! picker nil)
                 (flow/dispatch :common.comment.state.reactions/add-reaction comment-id e))
          categories (<sub :common.reactions.state.emoji/categories)
          emojis (<sub :common.reactions.state.emoji/emojis)]
      [:<>
       [:div {:style {:position "fixed" :inset 0 :z-index 9998}
              :on-mouse-down (fn [^js e] (.stopPropagation e) (reset! picker nil))}]
       [:div {:role "menu" :id "emoji-picker" :on-mouse-down #(.stopPropagation %) :on-key-down #(.stopPropagation %)
              :class "us-e3b9d6d2 us-25f16f4b us-14d2eb58 us-cb974c54"
              :style {:position "fixed" :left (- (+ (:x rect) (/ (:width rect) 2)) 165.5) :top (+ (:y rect) (:height rect) 8)
                      :width 331 :height 316 :overflow "hidden"
                      :background-color "var(--background,oklch(33% 0.029558 248))" :z-index 9999 :border-radius 8
                      :box-shadow "0 4px 12px rgba(0,0,0,0.3)"}}
        [:em-emoji-picker {:class "us-637ca093 us-91b9f439"
                           :ref (fn [el] (build-picker! el categories emojis pick))}]]])))

(defn- comment-link [vk id]
  (let [board (flow/sub @flow/app-db :items.state/item (:file-id vk))
        slug (items.model/item-slug board)
        short (items.model/short-id id)
        words (when (and slug (> (count slug) (inc (count (items.model/short-id (:item-id board))))))
                (subs slug 0 (- (count slug) (inc (count (items.model/short-id (:item-id board)))))))]
    (str (.-origin js/location) "/" (when (seq words) (str words "-")) "comment-" short)))

(defn- content-block [i [tag & nodes]]
  (let [text (apply str (filter string? nodes))
        quoted? (or (= :block-quote tag) (some #(and (map? %) (:quote-level %)) nodes))]
    (if quoted?
      [:blockquote {:key i :style (merge text-style {:margin 0 :padding-left 8 :min-height 22 :white-space "pre-wrap"
                                              :border-left "3px solid oklch(61% 0.148288 249)"})}
       text]
      [:p {:key i :style (merge text-style {:margin 0 :min-height 22 :white-space "pre-wrap"})} text])))

(defn comment-row
  "One comment of a thread. Original: the comment container (data-crid)."
  [vk c root? resolved? editing?]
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
          [:span {:class "us-3cab86ec us-5320e4c5 us-14d2eb58 us-af45ab3d"} name]
          [:time {:class "us-5320e4c5" :title (some-> published .toString)} (ago published)]]
         [:div {:class "us-095ad1d2 us-4f63e36b"}
          (when (or @hover? picker-here? @menu-open?)
            [:div {:class "us-095ad1d2 us-4bff2973"}
             [:button {:aria-expanded (boolean picker-here?) :aria-description "Add reaction..." :aria-label "Add emoji reaction"
                       :aria-haspopup "menu" :id (str "add-reaction-button-" id)
                       :on-mouse-enter (fn [^js e]
                                         (let [r (.getBoundingClientRect (.-currentTarget e))]
                                           (reset! tip {:x (+ (.-left r) (/ (.-width r) 2)) :y (.-top r)})))
                       :on-mouse-leave #(reset! tip nil)
                       :class "us-089367ae us-5f796b66 us-2166b37c us-f24a24a4 us-5d95e691 us-31dca1a2 us-f9dcf407 us-013d0d63 us-87e7337f"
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
              [:button {:class "us-089367ae us-013d0d63 us-87e7337f us-9f31f3bc us-a29ad855 us-2166b37c" :aria-label "Resolve"
                        :title "Resolve" :on-click #(flow/dispatch ::state/resolve id)}
               [icon/icon {:icon :comment-resolve-20}]]))
          [:div {:class "us-095ad1d2" :style {:position "relative"}}
           [:button {:class "us-089367ae us-0ac7f555 us-2166b37c us-013d0d63 us-87e7337f" :aria-label "More" :aria-haspopup "menu"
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
                               :on-click (fn [] (reset! menu-open? false) (flow/dispatch ::state/start-quote id))}]
              [menu/menu-item {:icon :pen-outline-20 :title "Edit" :container* :button :container-props {:type :button :role "menuitem"}
                               :on-click (fn [] (reset! menu-open? false) (flow/dispatch ::state/start-edit id))}]
              [menu/menu-item {:icon :delete-outline-20 :title "Delete" :danger? true :container* :button :container-props {:type :button :role "menuitem"}
                               :on-click (fn [] (reset! menu-open? false) (flow/dispatch ::state/delete vk id))}]])]]]
        (if editing?
          [composer {:user-id user-id :initial-text (state/content->text content)
                     :on-send #(flow/dispatch ::state/edit id %) :on-cancel #(flow/dispatch ::state/cancel)}]
          [:<>
           [:div {:class "us-6af6dbd8 us-f91108c3 us-bf33847e us-ad2f9a1c us-9506cca6"}
            [:div {:data-wc "readonly-container" :style {:cursor "text"}}
             (map-indexed content-block content)]]
           (when (and (empty? reactions) (or @hover? picker-here?))
             [:div {:style {:height 13}}])
           (when (seq reactions)
             [:div {:style {:display "flex" :gap 4 :margin-top 8 :margin-bottom 4 :flex-wrap "wrap"}}
              (for [[emoji n mine?] reactions]
                ^{:key emoji}
                [:button {:type "button"
                          :on-click #(flow/dispatch (if mine? :common.comment.state.reactions/remove-reaction :common.comment.state.reactions/add-reaction) id emoji)
                          :style (merge emoji-font {:height 24 :padding "0 6px" :border-radius 3 :background "transparent" :cursor "pointer"
                                                    :border (str "1px solid " (if mine? "oklch(51% 0.255129 301)" "rgba(255,255,255,0.2)"))
                                                    :color "oklch(1 0 248)" :font-size 14 :display "flex" :align-items "center" :gap 6})}
                 emoji [:span {:style {:font-size 12 :font-family "Dinsical, system-ui, sans-serif"}} n]])])])]
       (when (and @tip @hover? (not picker-here?))
         [:div {:style {:position "fixed" :left (:x @tip) :top (- (:y @tip) 36) :transform "translateX(-50%)" :z-index 9999
                        :padding "4px 8px" :border-radius 3 :background "oklch(0.2 0.03 248)" :color "#FFFFFF" :font-size 12
                        :line-height "16px" :white-space "nowrap" :pointer-events "none"}}
          "Add reaction..."])
       (when picker-here? [emoji-picker])])))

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
  (when-let [{:keys [object-id thread-id reply? editing] free-pos :pos :as open} (<sub ::state/open)]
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
                         :on-send #(save! vk %) :on-cancel #(flow/dispatch ::state/close)}]]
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
                              :on-click #(flow/dispatch ::state/start-reply)} "Reply…"]]]))])])))))
