(ns page.comments.views
  "Comments in a doc: the discussion under its text (threads of the doc as a
  whole), the comments on its text (a badge in the margin beside the text, and
  the box of the open thread), and the comments menu of the titlebar. The
  threads are the doc's comment items; their boxes are the board's
  (board.comment.box) on the light ground of a page. Original:
  editor.blockument.comment.views (the doc's comment views; the discussion
  Cmp, the gutter badges and boxes with state.dimensions) and the page
  titlebar's comments menu (main.js:304471-305045)."
  (:require [account.state.user :as user]
            [common.table.comment.state]
            [board.comment.box :as box]
            [board.comment.state :as comments]
            [common.comment.state.crud]
            [common.icon :refer [icon]]
            [editor.blockument.comment.state :as state]
            [editor.core.state.focus]
            [items.views.titlebar :as titlebar]
            [page.switch :as switch]
            [page.text-options.state]
            [red.react :as react]
            [reagent.core :as r]
            [uni.core :refer [cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- save!
  "Saves a comment written in a composer. Original: the comment editor's save."
  [vk text]
  (flow/dispatch :editor.core.state.focus/clear-focus)
  (flow/dispatch :editor.core.state.focus/set-dom-focus nil false)
  (flow/dispatch :common.comment.state.crud/save-comment vk text))

;; ---------------------------------------------------------------------------
;; The discussion

(defn- field-button
  "The closed field that opens a composer. Original: the 'Start a new thread…'
  and 'Reply…' fields."
  [text on-click]
  [:button {:type "button" :on-click on-click
            :class "us-65cc9983 us-6af6dbd8 us-6de7c6ef us-034b54e1 us-a7f9494e us-3cadfafb us-4286499f us-968353c9 us-5a744908 us-d4360c54"}
   text])

(defn- thread
  "A thread of the discussion: its first comment, the replies, and the reply
  field. Original: the discussion's thread view."
  [vk page-id root {:keys [thread-id reply? editing] :as open}]
  (let [id (:item-id root)
        replies (<sub ::comments/replies vk id)
        resolved? (comments/resolved? root)
        mine? (= thread-id id)
        user-id (<sub :account.state.user/user-id)]
    [:div {:class "us-4bff2973" :data-wc "discussion-thread" :data-thread-id (str id)}
     [:div {:class "us-bb24d6f0 us-7afabc68 us-70d97f88 us-81ad7a0e us-c780cd37"}]
     (when (or (seq replies) (and mine? reply?))
       [:div {:class "us-29a0b051 us-2c0f3c06 us-a7b331c0 us-e2682575 us-44a0e978 us-ff67b874 us-095ad1d2 us-4c8942f4"}
        [:div {:class "us-1e42ae65 us-282d0011 us-ca36272f us-4438d3d6 us-cdbacfc8 us-c780cd37 us-7e309789 us-f1e67b4d us-a4f455e9 us-687a0a88"}]])
     [box/comment-row vk root true resolved? (and mine? (= editing id)) true]
     [:div {:style {:margin-left 40}}
      (for [c replies]
        ^{:key (:item-id c)} [box/comment-row vk c false resolved? (and mine? (= editing (:item-id c))) true])
      (when-not resolved?
        (if (and mine? reply?)
          [box/composer {:user-id user-id :light? true :quote (:quote open)
                         :on-send #(save! vk %) :on-cancel #(flow/dispatch ::comments/cancel)}]
          [:div {:class "us-095ad1d2 us-4a125309" :style {:margin-top 8}}
           [box/avatar user-id]
           [:div {:class "us-687a0a88 us-8a5ccbd4"}
            [field-button "Reply…" #(flow/dispatch ::state/start-thread-reply page-id id)]]]))]]))

(defn discussion
  "The discussion at the end of doc `page-id`: shown once it has threads or
  its first comment is being written. Original: the discussion section of the
  doc (root-discussion-comments, discussion-open?)."
  [vk page-id]
  (let [threads (<sub ::state/discussion-threads page-id)
        show-resolved? (<sub ::state/show-resolved-comments?)
        open (<sub ::comments/open)
        composing? (<sub ::state/discussion-composing? page-id)
        user-id (<sub :account.state.user/user-id)
        threads (if show-resolved? threads (remove comments/resolved? threads))]
    (when (or (seq threads) composing?)
      [:div {:class "us-5a2febe5" :data-wc "discussion"
             :style {:max-width "var(--ideal-text-width)" :margin "0 auto" :border-top "1px solid var(--us-border-subtle-7ef9e9b5)"
                     :padding-top 36 :margin-bottom 80}}
       [:div {:class "us-a603c1c2 us-68b53c54"}
        [:div {:class "us-095ad1d2 us-201f068d"}
         [icon {:icon :comment-fill-2-12 :class "us-88260d98"}]
         [:div {:class "us-d2d58098 us-3cab86ec us-e0a3e778 us-1c68eee1 us-2f32db7d us-e99d3d96 us-aaf4226e"} "Discussion"]]]
       [:div {:class "us-4bff2973 us-bb24d6f0"}
        [:div {:class "us-095ad1d2 us-4a125309"}
         ;; (The composer shows the avatar itself.)
         (when-not composing? [box/avatar user-id])
         [:div {:class "us-687a0a88 us-8a5ccbd4"}
          (if composing?
            [box/composer {:user-id user-id :light? true
                           :on-send #(save! vk %) :on-cancel #(flow/dispatch ::comments/close)}]
            [field-button "Start a new thread…" #(flow/dispatch ::state/start-discussion page-id)])]]
        (for [root threads]
          ^{:key (:item-id root)} [thread vk page-id root open])]])))

;; ---------------------------------------------------------------------------
;; Comments on the text

(defn- measure
  "Where each tag's text starts, as the distance from the top of the
  scroller's content: {tag-id top}."
  [^js scroller tags]
  (let [top (.-top (.getBoundingClientRect scroller))]
    (into {} (keep (fn [tag-id]
                     (when-let [^js el (.querySelector scroller (str "[data-comment-tag=\"" tag-id "\"]"))]
                       [(str tag-id) (+ (.-scrollTop scroller) (- (.-top (.getBoundingClientRect el)) top))]))
                   tags))))

(defn- measure-cells
  "Where each commented cell's badge sits (its bottom left), as the distance
  from the scroller's content top left: {\"row-col\" {:x :y}}."
  [^js scroller cells]
  (let [box (.getBoundingClientRect scroller)]
    (into {} (keep (fn [[row col]]
                     (when-let [^js el (.querySelector scroller (str "#ce-" row "-" col))]
                       (let [r (.getBoundingClientRect el)]
                         [(str row "-" col) {:x (+ (.-scrollLeft scroller) (- (.-left r) (.-left box)) 17)
                                             :y (+ (.-scrollTop scroller) (- (.-bottom r) (.-top box)) -3)}])))
                   cells))))

(defn- cell-badge [{:keys [x y]} user-id open? on-click]
  [:button {:type "button" :aria-label "Comment thread" :data-cell-comment true :on-click on-click :on-mouse-down #(.stopPropagation %)
            :style {:position "absolute" :left (- x 12) :top (- y 12) :width 24 :height 24 :padding 0 :pointer-events "auto"
                    :border-radius "50%" :background "none" :cursor "pointer" :overflow "hidden"
                    :box-shadow (when open? "0 0 0 1.5px var(--us-fg-accent-blue-5536ed72)")
                    :border 0}}
   [:span {:style {:display "block" :width 32 :height 32 :transform "scale(0.75)" :transform-origin "0 0"}}
    [box/avatar user-id]]])

(defn- gutter*
  [vk page-id]
  (let [threads (<sub ::state/text-threads page-id)
        cell-threads (<sub :common.table.comment.state/doc-threads page-id)
        show-resolved? (<sub ::state/show-resolved-comments?)
        threads (if show-resolved? threads (remove (comp comments/resolved? :root) threads))
        open (<sub ::comments/open)
        {:keys [ideal-text-width]} (<sub :page.text-options.state/metrics)
        tags (cond-> (mapv :tag-id threads)
               (and (:tag-id open) (not-any? #{(:tag-id open)} (map :tag-id threads))) (conj (:tag-id open)))
        cells (cond-> (mapv (comp :attached-to-id :data) cell-threads)
                (vector? (:object-id open)) (conj (:object-id open)))
        [tops set-tops!] (react/use-state {})
        [spots set-spots!] (react/use-state {})
        root (react/use-ref nil)
        update! (fn []
                  (when-let [^js sc (some-> (.-current root) (.closest "[data-wc=page-viewport]"))]
                    (let [t (measure sc tags)
                          c (measure-cells sc cells)]
                      (set-tops! (fn [old] (if (= old t) old t)))
                      (set-spots! (fn [old] (if (= old c) old c))))))]
    ;; A press elsewhere lets go of the open comment on a cell (its badge stays).
    (react/use-effect
     (fn []
       (let [h (fn [^js e]
                 (when (and (vector? (:object-id (flow/sub @flow/app-db ::comments/open)))
                            (not (.closest (.-target e) "[data-cell-comment],[data-wc=contextbar],[role=menubar]")))
                   (flow/dispatch ::comments/close)))]
         (js/window.addEventListener "mousedown" h true)
         #(js/window.removeEventListener "mousedown" h true)))
     #js [])
    (react/use-effect
     (fn []
       (let [^js sc (some-> (.-current root) (.closest "[data-wc=page-viewport]"))
             editor (some-> sc (.querySelector "[data-slate-editor]"))
             obs (js/MutationObserver. (fn [_] (update!)))]
         (update!)
         (when editor (.observe obs editor #js {:subtree true :childList true :characterData true}))
         (js/window.addEventListener "resize" update!)
         #(do (.disconnect obs) (js/window.removeEventListener "resize" update!))))
     #js [(apply str tags) (str ideal-text-width) (pr-str cells)])
    (let [x (str "calc(50% + " (/ ideal-text-width 2) "px + 16px)")
          user-id (<sub :account.state.user/user-id)]
      [:div {:ref #(set! (.-current root) %) :data-wc "comment-gutter"
             :style {:position "absolute" :top 0 :left 0 :width "100%" :height 0 :pointer-events "none" :z-index 10}}
       (for [{:keys [root tag-id]} threads
             :let [top (get tops (str tag-id))]
             :when top]
         ^{:key (str tag-id)}
         [:button {:type "button" :aria-label "Comment thread" :data-comment-badge (str tag-id)
                   :on-click #(flow/dispatch ::state/open-tag page-id tag-id)
                   :style {:position "absolute" :left x :top (+ top 1) :pointer-events "auto" :border 0 :background "none" :padding 0
                           :cursor "pointer" :opacity (if (comments/resolved? root) 0.5 1)}}
          [box/avatar (get-in root [:data :user-id])]])
       ;; The comments on table cells: a badge at the cell's bottom left, the
       ;; box of the open one below it.
       (for [root cell-threads
             :let [at (get-in root [:data :attached-to-id])
                   spot (get spots (str (first at) "-" (second at)))]
             :when spot]
         ^{:key (str "cell" (:item-id root))}
         [cell-badge spot (get-in root [:data :user-id]) (= (:item-id root) (:thread-id open))
          #(flow/dispatch ::comments/open-thread (:item-id root))])
       (when (and (vector? (:object-id open)) (nil? (:thread-id open)))
         (when-let [spot (get spots (str (first (:object-id open)) "-" (second (:object-id open))))]
           ^{:key "cell-pending"} [cell-badge spot user-id true (fn [])]))
       (when (vector? (:object-id open))
         (let [at (if (:thread-id open)
                    (some #(when (= (:thread-id open) (:item-id %)) (get-in % [:data :attached-to-id])) cell-threads)
                    (:object-id open))]
           (when-let [{:keys [x y]} (get spots (str (first at) "-" (second at)))]
             ^{:key "cell-box"}
             [:div {:data-cell-comment true :style {:position "absolute" :left (- x 32) :top (+ y 22) :pointer-events "auto"}
                    :on-mouse-down #(.stopPropagation %)}
              [box/shell 0 0 [box/thread-content vk open {:on-cancel #(flow/dispatch ::comments/cancel)}]]])))
       (when-let [tag-id (:tag-id open)]
         (when-let [top (get tops (str tag-id))]
           ^{:key (str "box" tag-id)}
           [:div {:style {:position "absolute" :left (str "calc(" x " + 36px)") :top (- top 6) :pointer-events "auto"}
                  :on-mouse-down #(.stopPropagation %)}
            [box/shell 0 0
             [box/thread-content vk open {:on-cancel #(flow/dispatch ::state/give-up-comment vk page-id)}]]]))])))

(defn gutter
  "The margin beside a doc's text: a badge at each commented text, and the
  box of the open thread. Original: the comment gutter (comment-gutter-pos,
  gutter-thread-rect, avatar-gutter-rect)."
  [vk page-id]
  [:f> gutter* vk page-id])

;; ---------------------------------------------------------------------------
;; The titlebar's comments menu

(defn comments-menu
  "The button of the doc's titlebar and its menu: whether resolved comments
  show, and whether all comments notify. Original: the comments button and
  its menu (comments-menu, main.js:304471-305045)."
  []
  (r/with-let [open? (r/atom false)]
    (let [show-resolved? (<sub ::state/show-resolved-comments?)
          notify? (<sub ::state/notify-all-comments?)
          toggle! (fn [^js e] (.stopPropagation e) (swap! open? not))
          close! (fn [] (reset! open? false))
          row (fn [label on? event]
                [:label {:class "us-18c54492 us-095ad1d2 us-089367ae"}
                 [:span {:class "us-86e79ae0 us-35a9879a us-687a0a88"} label]
                 [switch/switch {:on? on? :on-click #(flow/dispatch event (not on?))}]])]
      [:div {:class "us-e56d58ed us-9750bd04" :style {:position "relative"}}
       [titlebar/group-button {:aria {:label "Comments" :expanded (boolean @open?)} :tooltip "Comments"
                               :selected? (boolean @open?)
                               :on-click toggle!}
        [icon {:icon :comment-outline-20}]]
       (when @open?
         [:<>
          [:div {:style {:position "fixed" :inset 0 :z-index 399} :on-mouse-down close!}]
          [:div {:class "us-b714648c us-cb9d2777 us-795f0aa8 us-1f455b90 us-4bff2973 us-3b218c0c us-c54f19f1 contextbar-theme-dark"
                 :id "comments-menu" :data-wc "comments-menu"
                 :style {:position "absolute" :right 0 :top 43 :z-index 400
                         "--shortcut-bg-color" "var(--us-bg-shortcut-elevated-d8f0b109)"
                         "--shortcut-color" "var(--us-fg-base-elevated-88b39708)"}}
           [:div {:class "us-4286499f us-70486abe us-bf33847e us-095ad1d2 us-4c8942f4 us-e7bddfd9 us-f71342bd us-568eba7c"}
            (row "Show resolved comments" show-resolved? ::state/set-show-resolved-comments)
            (row "Receive notifications for all comments" notify? ::state/set-notify-all-comments)]]])])))
