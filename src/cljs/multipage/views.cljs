(ns multipage.views
  "The tabbed folder's chrome: its titlebar over a row of tabs, one per page,
  around the page shown. Original: multipage.views (THi: SHi's titlebar over
  NHi's tabs; main.js:363540-363880, 513852-514000). A tab (IHi) is the
  page's icon and title, which renames the page when its tab is selected,
  and a chevron that opens the page's actions menu. Tabs are dragged along
  the row to reorder them (multipage.state.dnd: the dragged tab follows the
  pointer and lands after the tabs it passed; the original also animates the
  others)."
  (:require [ai.chat.state]
            [board.contextbar.views.controls :as controls]
            [board.template.state]
            [clojure.string :as str]
            [command.registry :as registry]
            [common.button :as button]
            [common.fixed-menu :as fixed-menu]
            [common.icon :refer [icon]]
            [common.link :refer [link]]
            [common.tooltip :refer [tooltip]]
            [file.state.create]
            [file.titlebar.views :as file-titlebar]
            [folder.state.tabbed-layout]
            [items.model :as model]
            [items.new.state.actions]
            [items.state]
            [items.state.access]
            [items.url]
            [items.views.content :as content]
            [items.views.meta]
            [items.views.titlebar :as titlebar]
            [items.views.titlebar.actions-menu :as actions-menu]
            [multipage.state :as state]
            [red.keyboard.views :as kb]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defmethod content/wrap-in-parent-content? :multipage [_] true)

;; ---------------------------------------------------------------------------
;; Adding pages

(def ^:private new-tab-menu-id (str (gensym "multipage-new-tab")))

(defn- new-tab-button
  "The + after the tabs, which opens what to add. Original: EHi with BHi
  (the button) and DHi (its menu, data-wc multipage-new-tab)."
  [multipage-id]
  (r/with-let [open? (r/atom false)
               anchor (atom nil)]
    [:<>
     [tooltip {:tooltip (when-not @open? "Add new page") :alignment :bottom :distance 8}
      [:button {:type :button :data-wc "multipage-add-page" :aria-label "Add new page" :aria-haspopup :menu
                :aria-expanded @open? :ref #(reset! anchor %)
                :on-click (fn [e] (controls/show-popup! e open? new-tab-menu-id))
                :class (cx "us-24380132"
                           (css :align-items :center :align-self :stretch :background-image :none :border-style :none
                                :color :inherit :cursor :pointer :display :flex :font :inherit :line-height :inherit
                                :padding-inline "2px"))}
       [:span {:class (cx (css :align-items :center :background-color (v :bg-titlebar) :border-radius "4px"
                               :border-color (v :border-base) :border-width "1px" :border-style :solid
                               :color (v :fg-base) :display :flex :width "20px" :height "20px" :justify-content :center)
                          (if @open? (css :box-shadow (v :shadow-subtler)) (css :box-shadow (v :shadow-subtlest)))
                          [(css "@media (hover:hover) .us-24380132:hover &" {:box-shadow (v :shadow-subtler)})
                           (css "@media (hover:hover) .us-24380132:hover &" {:color (v :fg-accent-purple)})])}
        [icon {:icon :plus-small-16}]]]]
     (when @open?
       [fixed-menu/fixed-menu {:el- anchor :align {:x-align :left :y-distance 4} :shrink-to-viewport? true}
        [controls/popover {:id new-tab-menu-id :size :medium
                       :class (css :display :block :position :relative :padding-block "6px" :padding-inline "2px" :width "220px")}
         [:div {:role :menu :data-wc "multipage-new-tab"}
          [actions-menu/page-type-items (fn [type]
                             (reset! open? false)
                             (flow/dispatch ::state/add-tab multipage-id type))]]]])]))

;; ---------------------------------------------------------------------------
;; Tabs

(defn- tab-class
  "Original: Uqj."
  [{:keys [selected? hover? dragging?]}]
  (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1
           :align-items :center :background-color (v :bg-titlebar))
      (if (or selected? hover? dragging?)
        (css :border-color (v :border-base) :border-width "1px" :border-style :solid)
        (css :border-color "#0000" :border-width "1px" :border-style :solid))
      (css :border-radius "8px")
      (when (or selected? hover?) (css :box-shadow (v :shadow-subtler)))
      (css :display :flex :height "30px" :line-height 1 :margin-right "6px" :max-width "300px" :user-select :none
           :padding-left "1px")))

(defn- title-color
  "Original: wxi."
  [selected? hover?]
  (cond selected? nil hover? "var(--us-fg-subtle-ec02c4a4)" :else "var(--us-fg-subtler-5522f09d)"))

(defn- tab-more
  "The chevron of a tab: the page's actions, for the selected tab. Original: FHi."
  [{:keys [page selected? open? on-click]}]
  [tooltip {:tooltip (when (and selected? (not open?)) (str (str/capitalize (model/item-type-name page)) " actions"))
            :distance 19 :alignment :bottom}
   [:div {:class (cx (css :align-self :stretch :display :flex :margin-left "-2px" :position :relative :z-index 1)
                     (if selected? (css :flex-shrink 0) (css :flex-shrink 1)))}
    [:button {:type :button :aria-label "More" :aria-expanded (boolean open?) :data-wc "multipage-tab-more"
              :tab-index (if selected? 0 -1)
              :on-click on-click
              :class (cx "us-33c24e12"
                         (css :background-image :none :border-style :none :cursor :pointer :font :inherit
                              :line-height :inherit :padding 0 :align-items :center :align-self :stretch :display :flex
                              :justify-content :center :position :relative :width "20px")
                         (if selected? (css :color (v :fg-base)) (css :color (v :fg-subtle)))
                         (when-not selected? (css :pointer-events :none)))}
     [icon {:icon :chevron-down-16 :width 14 :height 14
            :class (cx (css :border-radius "3px" :margin-left "-4px" :position :relative)
                       (when selected?
                         (cx (when open? (css :background-color (v :bg-button-secondary-hover)))
                             [(css "@media (hover:hover) .us-33c24e12:hover &" {:background-color (v :bg-button-secondary-hover)})])))}]]]])

(defn- tab
  "One page. Original: IHi (with HHi, its icon and title). The selected tab's
  title renames the page; its chevron opens the page's actions menu, and
  shift-defmod-i its info. A tab of a writable folder is dragged along the
  row (`drag`, see `tabs`)."
  [{:keys [page selected? drag writable? on-down]}]
  (r/with-let [hover? (r/atom false)
               menu-open? (r/atom false)
               info-open? (r/atom false)
               anchor (atom nil)
               toggle-info! (fn [e]
                              (reset! menu-open? false)
                              (if @info-open?
                                (reset! info-open? false)
                                (controls/show-popup! e info-open? actions-menu/info-id)))]
    (let [item-id (:item-id page)
          dragging? (= item-id (:id @drag))
          dragging-other? (and (:moved? @drag) (not dragging?))]
      [:div {:class (cx (css :position :relative) (when dragging-other? (css :pointer-events :none)))
             :data-multipage-tabs-id (str item-id)
             :ref #(reset! anchor %)
             ;; The dragged tab follows the pointer, which lets go over what is under it (no click on the tab).
             :style (when dragging? {:transform (str "translateX(" (:dx @drag) "px)") :z-index 2 :cursor :grabbing
                                     :pointer-events (when (:moved? @drag) :none)})}
       (when selected?
         [:<>
          [kb/bindings {actions-menu/info-shortcut #(do (toggle-info! nil) true)}]
          (when (= :file (:item-type page))
            [registry/command {:id :file-info :title (str (str/capitalize (model/item-type-name page)) " info")
                               :icon :info-20 :category :file :shortcut actions-menu/info-shortcut
                               :on-invoke-fn #(toggle-info! nil)}])])
       [link {:route (<sub :items.url/labeled-route page)
              :data-wc "multipage-tab"
              :data-item-id (str item-id)
              :draggable false
              :role :tab
              :aria-selected (boolean selected?)
              :aria-current (when selected? "page")
              ;; The selected tab stays: a click on its title renames it, on its chevron opens the menu.
              :on-click-capture (fn [^js e] (when selected? (.preventDefault e)))
              :should-route-f (fn [_] (and (not selected?) (not (:moved? @drag))))
              :on-mouse-down (when writable? #(on-down % item-id))
              :on-mouse-enter #(reset! hover? true)
              :on-mouse-leave #(reset! hover? false)
              :class (tab-class {:selected? selected? :hover? @hover? :dragging? dragging?})}
        [titlebar/item-icon {:item page :enabled? selected? :size 16 :color (title-color selected? @hover?)
                             :style {:margin-right "-2px"}}]
        [titlebar/title {:item page :disabled? (not selected?) :compact? true :shrink? true
                         :style (when-let [c (title-color selected? @hover?)] {:color c})}]
        [tab-more {:page page :selected? selected? :open? (or @menu-open? @info-open?)
                   :on-click (fn [^js e]
                               (.preventDefault e)
                               (.stopPropagation e)
                               (reset! info-open? false)
                               (controls/show-popup! e menu-open? actions-menu/actions-menu-id))}]]
       (when (or @menu-open? @info-open?)
         [fixed-menu/fixed-menu {:el- anchor :align {:x-align :left :y-distance 5} :shrink-to-viewport? true
                                 :style {:width :max-content :min-width 250}}
          (if @menu-open?
            ^{:key "actions"} [actions-menu/actions-menu {:id actions-menu/actions-menu-id :item page :active? selected?
                                                          :close-menu #(reset! menu-open? false)
                                                          :toggle-get-info toggle-info!}]
            ^{:key "info"} [actions-menu/info-panel {:item page}])])])))

(defn- drop-index
  "Where the dragged tab lands: after the other tabs whose centers it has
  passed. Original: multipage.state.dnd/sibling-index."
  [{:keys [id dx centers]}]
  (let [own (get centers id)
        center (+ own dx)]
    (count (filter #(< (val %) center) (dissoc centers id)))))

(defn- tabs-row-class
  "Original: Tqj."
  []
  (css :align-items :center :background-color (v :bg-titlebar) :display :grid :grid-auto-flow "column dense"
       :grid-template-columns "repeat(auto-fit,minmax(0,max-content))" :height "42px" :padding-inline "16px"
       :padding-top "3px" :padding-bottom "9px"))

(defn- tabs
  "The row of tabs and the + (for people who can add pages); nothing for
  readers of a folder without pages. Original: NHi in MHi."
  [multipage-id]
  (r/with-let [drag (r/atom nil)
               row (atom nil)
               move! (fn [^js e]
                       (when-let [{:keys [x0]} @drag]
                         (let [dx (- (.-clientX e) x0)]
                           (swap! drag assoc :dx dx :moved? (or (:moved? @drag) (< 4 (js/Math.abs dx)))))))
               up! (fn up! [_]
                     (js/window.removeEventListener "mousemove" move!)
                     (js/window.removeEventListener "mouseup" up!)
                     (let [d @drag]
                       (when (:moved? d)
                         (flow/dispatch ::state/move-page (:id d) (drop-index d)))
                       ;; The click that ends the drag must not open the tab.
                       (js/setTimeout #(reset! drag nil) 0)
                       (when d (swap! drag assoc :id nil :dx 0))))
               down! (fn [^js e id]
                       ;; Not from the title being renamed or the chevron.
                       (when (and (zero? (.-button e)) (not (.closest (.-target e) "input,[data-wc=multipage-tab-more]")))
                         (let [centers (into {}
                                             (for [^js el (array-seq (.querySelectorAll @row "[data-wc=multipage-tab]"))
                                                   :let [r (.getBoundingClientRect el)]]
                                               [(uuid (.getAttribute el "data-item-id")) (+ (.-left r) (/ (.-width r) 2))]))]
                           (reset! drag {:id id :x0 (.-clientX e) :dx 0 :moved? false :centers centers})
                           (js/window.addEventListener "mousemove" move!)
                           (js/window.addEventListener "mouseup" up!))))]
    (let [page-ids (<sub ::state/page-ids multipage-id)
          selected (<sub ::state/selected-page-id multipage-id)
          writable? (<sub :items.state.access/can-write-content? multipage-id)]
      (when (or (seq page-ids) writable?)
        [:div {:role :tablist :ref #(reset! row %) :data-wc "multipage-tabs" :class (tabs-row-class)}
         (doall (for [id page-ids]
                  ^{:key id} [tab {:page (<sub :items.state/item id) :selected? (= id selected) :drag drag
                                   :writable? writable? :on-down down!}]))
         (when writable? [new-tab-button multipage-id])]))))

;; ---------------------------------------------------------------------------
;; Titlebar

(defn- multipage-titlebar
  "The tabbed folder's titlebar: its own breadcrumbs, title and menu on the
  left, and the shown page's people, sharing and actions on the right.
  Original: SHi (QHi and RHi)."
  [item page]
  (let [shown (or page item)]
    [titlebar/bar {:style {:box-shadow "none"}}
     [:div {:class (css :display :flex :align-items :center :flex 1 :min-width 0)}
      [:f> titlebar/breadcrumbs {:item item}]
      [titlebar/item-icon {:item item}]
      [:div {:class (css :display :flex :align-items :center :flex 1 :min-width 0 :width 0)}
       [titlebar/title {:item item :shrink? true}]
       ;; Its menu has no info (OHi: V3h with x6i false).
       [titlebar/more {:item item :info-enabled? false}]
       [titlebar/favorite-star {:item item}]
       [titlebar/sync-indicator]]]
     [file-titlebar/right-side-for shown]]))

(defmethod titlebar/titlebar* :multipage [{:keys [item]}] [multipage-titlebar item nil])

(defn- chrome
  "The titlebar over the tabs. Original: THi."
  [multipage page]
  [:div {:class (css :box-shadow (v :titlebar-shadow) :position :relative :z-index 1 :flex-shrink 0)}
   [multipage-titlebar multipage page]
   [tabs (:item-id multipage)]])

;; A page inside a tabbed folder: the folder's bar and tabs over the page.
(defmethod content/parent-content* :multipage [{:keys [parent-id item-id]} & children]
  (let [parent (<sub :items.state/item parent-id)
        page (<sub :items.state/item item-id)]
    (into [:div {:class (css :display :flex :flex-direction :column :flex 1 :min-width 0 :position :relative)}
           [chrome parent page]]
          ;; z-index 0, as the original's: the page (a board's toolbar) stays under the chrome's popups.
          [(into [:div {:class (css :display :flex :flex 1 :position :relative :min-height 0 :z-index 0)}] children)])))

;; A tabbed folder without pages.
(defmethod content/content* :multipage [item _]
  [:div {:class (css :display :flex :flex-direction :column :flex 1 :min-width 0)}
   [tabs (:item-id item)]
   [:div {:class (css :flex 1 :display :flex :align-items :center :justify-content :center :color (v :fg-subtle))}
    [:div {:style {:display :flex :gap "8px"}}
     [button/styled-button {:variant :primary :size :s :on-click #(flow/dispatch ::state/add-page (:item-id item))}
      "Add a page"]
     ;; Original: the new-tab view's Ask agent... (mxi), where the agent is.
     (when (<sub :ai.chat.state/ask-agent-available?)
       [button/styled-button {:variant :secondary :size :s :data-wc "multipage-ask-agent"
                              :on-click #(flow/dispatch :ai.chat.state/ask-agent {:parent-id (:item-id item) :from :multipage-tabs})}
        "Ask agent..."])]]])
