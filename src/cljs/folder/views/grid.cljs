(ns folder.views.grid
  "A folder's items as cards or as a list, grouped by the sort field, below a
  sort header with the grid/list switch. Original: sqi (main.js:349495), the
  grid mci/ici/gci (347185-347330), the list Opi/Mpi/Lpi/Kpi (349212-349400)
  and its columns yqi/zpi, the header kgj/Qbi/Bej/Zdj (346700-347050,
  504600-505000), the display mode switch Nbi/Jbi/Mbi, and the card zHh
  (items.views.card, 333560-333660)."
  (:require [account.avatar.state]
            [common.avatar :as avatar]
            [app.context-menu.views :as context-menu]
            [app.pane.views :as pane-views]
            [app.views.snacks :as snacks]
            [clojure.string :as str]
            [common.button :as button]
            [common.hover :refer [hoverable]]
            [common.icon :refer [icon]]
            [common.link :refer [link]]
            [common.masked-text :refer [masked-text]]
            [color-mode.state]
            [board.share.out :as board-out]
            [command.registry :as registry]
            [common.resize :as resize]
            [common.shortcut]
            [common.tooltip :refer [tooltip]]
            [fancy.table.sort-dropdown]
            [folder.multiselect.state :as multiselect]
            [goog.date :as gdate]
            [goog.i18n.DateTimeFormat]
            [goog.i18n.TimeZone]
            [multipage.state :as multipage]
            [items.dnd.accept :as dnd]
            [items.dnd.navitem.state]
            [items.explorer.state :as explorer]
            [items.model :as model]
            [items.model.tree :as tree]
            [items.state :as items]
            [items.state.access]
            [items.state.tree]
            [items.url]
            [items.views.meta :as meta]
            [local.sample :as sample]
            [navbar.views.items :as nav-items]
            [reagent.core :as r]
            [red.content-size]
            [red.dom :as dom]
            [red.keyboard.views :as kb]
            [red.react :as react]
            [search.state.combined-menu]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

;; ---------------------------------------------------------------------------
;; Sort fields

(defn- created [item] (:created item))
(defn- updated [item] (or (get-in item [:data :updated]) (created item)))
(defn- created-by [item] (get-in item [:data :created-by]))
(defn- updated-by
  "Original: $W.LQa."
  [item]
  (or (get-in item [:data :updated-by])
      (when-not (get-in item [:data :updated]) (created-by item))))

(defn- start-of-day [^js date]
  (doto (gdate/DateTime. (.getFullYear date) (.getMonth date) (.getDate date))))

(defn- date-group
  "Original: OGn."
  ([t] (date-group t (gdate/DateTime.)))
  ([t ^js now]
   (let [ms (some-> t .valueOf)
         days-ago #(.valueOf (doto (.clone now) (.add (gdate/Interval. 0 0 (- %)))))
         months-ago #(.valueOf (doto (.clone now) (.add (gdate/Interval. 0 (- %)))))]
     (cond (nil? ms) :unknown
           (>= ms (.valueOf (start-of-day now))) :today
           (>= ms (.valueOf (start-of-day (doto (.clone now) (.add (gdate/Interval. 0 0 -1)))))) :yesterday
           (>= ms (days-ago 7)) :days-7
           (>= ms (days-ago 30)) :days-30
           (>= ms (months-ago 6)) :months-6
           (>= ms (months-ago 12)) :months-12
           :else :year-plus))))

(def ^:private date-headings
  "Original: Qej."
  {:today "Today" :yesterday "Yesterday" :days-7 "Last 7 days" :days-30 "Last 30 days" :months-6 "Last 6 months"
   :months-12 "More than 6 months ago" :year-plus "More than a year ago"})

(defn- date-heading
  "Original: Qej (as a group heading)."
  [{:keys [group-key]}]
  (get date-headings group-key))

(defn- user-name [user-id] (some-> (<sub :account.avatar.state/user-avatar user-id) :name))

(declare avatar-name)

(defn- user-heading
  "Original: Cnj."
  [{:keys [group-key]}]
  [avatar-name {:user-id group-key :selected? true}])

(defn- compare-labels
  "Original: vEa (a collator compare)."
  [a b]
  (.compare (js/Intl.Collator.) (or a "") (or b "")))

(defn- newest-first [f] (fn [items] (sort-by #(- (f %)) items)))

(def fields
  "The sort fields of a folder. Original: Lnj."
  {:name {:sort-label "Name" :sort-option-group [0 0]
          :item-sort-fn #(sort-by model/item-label compare-labels %)}
   :created {:sort-label "Date created" :sort-option-group [1 0] :group-heading* date-heading
             :item-sort-fn (newest-first created)
             :group-fn #(group-by (comp date-group created) %)
             :group-sort-fn (newest-first (comp created first second))}
   :created-by {:sort-label "Created by" :sort-option-group [1 1] :group-heading* user-heading
                :item-sort-fn (newest-first created)
                :group-fn #(group-by created-by %)
                :group-sort-fn #(sort-by (comp user-name key) compare-labels %)}
   :updated {:sort-label "Date modified" :sort-option-group [1 2] :group-heading* date-heading
             :item-sort-fn (newest-first updated)
             :group-fn #(group-by (comp date-group updated) %)
             :group-sort-fn (newest-first (comp updated first second))}
   :updated-by {:sort-label "Modified by" :sort-option-group [1 3] :group-heading* user-heading
                :item-sort-fn (newest-first updated)
                :group-fn #(group-by updated-by %)
                :group-sort-fn #(sort-by (comp user-name key) compare-labels %)}
   nil {:key nil :sort-option-group [2 0] :sort-label "Manually sorted"}})

(defn- start-indexes
  "[[{:key k :start-index i} items] …]. As in the original, each group's
  start index is the size of the group before it. Original: Xej."
  [groups]
  (first (reduce (fn [[out i] [k xs]] [(conj out [{:start-index i :key k} xs]) (count xs)])
                 [[] 0] groups)))

(defn- sorted-groups
  "Original: ofj."
  [{:keys [field reversed?]} items]
  (let [{:keys [item-sort-fn group-sort-fn] :or {}} field
        group-fn (or (:group-fn field) #(group-by (constantly nil) %))
        reversible? (get field :item-sort-reversible? true)
        items (if item-sort-fn (item-sort-fn items) items)
        items (if (and item-sort-fn reversed? reversible?) (reverse items) items)
        groups (group-fn items)
        groups (if group-sort-fn (group-sort-fn groups) groups)
        groups (if (and group-sort-fn reversed?) (reverse groups) groups)]
    (start-indexes groups)))

(defn- take-rendered
  "The first `n` items of the groups. Original: qfj."
  [groups n]
  (into [] (comp (mapcat second) (take n)) groups))

(defn- rendered-part
  "The items of a group that fall within the first `n`. Original: zai."
  [items start n]
  (if (< n (+ start (count items))) (take (- n start) items) items))

;; ---------------------------------------------------------------------------
;; Cells

(def date-class
  "Original: Ddj."
  (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400 :line-height 1.4 "us-70ae1703"
       :color (v :fg-subtle) :line-height "22px" :white-space :nowrap))

(def ^:private date-format (delay (goog.i18n.DateTimeFormat. "MMM dd, yyyy")))

(defn format-date
  "Original: $W.nm with Edj (\"MMM dd, yyyy\", in UTC)."
  [t]
  (.format @date-format (js/Date. (.valueOf t)) (goog.i18n.TimeZone/createTimeZone 0)))

(defn- date-cell
  "Original: Fdj."
  [{:keys [date]}]
  (when date
    [snacks/time-el {:unix-timestamp date :class date-class} (format-date date)]))

(defn- avatar-name
  "A user's avatar and name. Original: fjj."
  [{:keys [user-id selected?]}]
  (when-let [avatar (<sub :account.avatar.state/user-avatar user-id)]
    [tooltip {:tooltip (:name avatar) :distance 8 :delay :long :alignment :top}
     [:div {:class (css :align-items :center :display :flex :max-width "100%" :width :max-content :user-select :text)}
      ;; Local items carry no creator, so this only shows with a server.
      [avatar/avatar {:avatar avatar :size 20 :class (when-not selected? "us-1a5bc3b9")}]
      (when-not (<sub :red.content-size/mini?)
        [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400 :line-height 1.4
                               "us-70ae1703")
                          (css :color (v :fg-subtle) :line-height "22px" :margin-left "8px" :flex 1 :overflow :hidden
                               :text-overflow :ellipsis :white-space :nowrap "us-dae0b73e us-7abbff65 us-bc32e561"))}
         (:name avatar)])]]))

(defn- movable?
  "Original: LF."
  [item]
  (tree/orderable-tree-item? item))

(defn- select-click
  "Toggles the item's selection, or with shift selects through it.
  Original: Uai."
  [^js e item-id sibling-ids pane-id]
  (.preventDefault e)
  (.stopPropagation e)
  (if (.-shiftKey e)
    (flow/dispatch ::multiselect/select-through item-id sibling-ids pane-id)
    (flow/dispatch ::multiselect/toggle-item-selection item-id pane-id)))

(defn- can-accept-drop?
  "Whether dropping before or after an item only works in the manual order
  (no sort mode). Original: Hbi."
  [sort-mode {:keys [pos] :as drop}]
  (when (dnd/can-accept-drop? drop)
    (if (#{:before :after} pos) (nil? sort-mode) true)))

(defn- vertical-line
  "A line with a dot at each end, to the left or the right of a card.
  Original: Ybi."
  [item-id]
  (when-let [side (cond (<sub :items.dnd.navitem.state/target-before-item-id? item-id) :left
                        (<sub :items.dnd.navitem.state/target-after-item-id? item-id) :right)]
    (let [dot (css :position :absolute :left 0 :width "8px" :height "8px")
          dot-style (css :border-color (v :fg-accent-blue) :border-width "2px" :border-style :solid
                         :background-color (v :bg-raised) :border-radius "4px")]
      [:div {:class (cx (css :position :absolute :top "-3px" :width "8px" :height "calc(100% + 6px)" :z-index 1 :pointer-events :none)
                        (if (= side :left) (css :left "-4px") (css :right "-4px")))}
       [:div {:class (css :position :absolute :top 0 :left "3px" :width "2px" :height "100%" :background-color (v :fg-accent-blue))}]
       [:div {:class (cx dot (css :top 0) dot-style)}]
       [:div {:class (cx dot (css :bottom 0) dot-style)}]])))

(defn- box-indicator
  "The box around the card or row that would receive a drop. Original: Xbi/Api."
  [full-height?]
  [:div {:class (cx (css :position :absolute :top 0 :left 0 :width "100%" :z-index 1 :border-radius "2px" :pointer-events :none)
                    (if full-height? (css :height "100%") (css :height "calc(100% - 6px)"))
                    (css :border-color (v :fg-accent-blue) :border-width "2px" :border-style :solid))}])

(defn- grid-indicator
  "Where a drop would go, for the cards. Original: Zbi."
  [item-id]
  (if (<sub :items.dnd.navitem.state/target-parent-item-id? item-id)
    [box-indicator true]
    [vertical-line item-id]))

(defn- horizontal-line
  "A line with a dot at its start, above or below a row. Original: Bpi."
  [item-id]
  (when-let [side (cond (<sub :items.dnd.navitem.state/target-before-item-id? item-id) :before
                        (<sub :items.dnd.navitem.state/target-after-item-id? item-id) :after)]
    [:div {:class (cx (css :position :absolute :left 0 :width "100%" :height "8px" :z-index 1 :pointer-events :none)
                      (if (= side :after) (css :bottom "-1px") (css :top "-7px")))}
     [:div {:class (css :position :absolute :top "3px" :left 0 :width "100%" :height "2px" :background-color (v :fg-accent-blue))}]
     [:div {:class (cx (css :position :absolute :top 0 :left "-8px" :width "8px" :height "8px")
                       (css :border-color (v :fg-accent-blue) :border-width "2px" :border-style :solid
                            :background-color (v :bg-raised) :border-radius "4px"))}]]))

(defn- list-indicator
  "Where a drop would go, for the rows. Original: Cpi."
  [item-id]
  (if (<sub :items.dnd.navitem.state/target-parent-item-id? item-id)
    [box-indicator false]
    [horizontal-line item-id]))

(defn- checkbox
  "Original: $ai."
  [{:keys [item selected? sibling-ids class]}]
  (r/with-let [hover (r/atom false)]
    (let [pane-id (:pane-id (:pane (react/use-context pane-views/pane-context)))]
      [hoverable {:hover- hover}
       [:button {:role :checkbox
                 :aria-checked (boolean selected?)
                 :aria-label (str "Select " (model/item-label item))
                 :class (cx (css :cursor :pointer) class)
                 :on-click (fn [e] (select-click e (:item-id item) sibling-ids pane-id))}
        [:span {:class (cx (cond selected? (css :box-shadow "inset 0 0 0 1px var(--border-accent-blue)")
                                 @hover (css :box-shadow "inset 0 0 0 1px var(--border-select-hover)")
                                 :else (css :box-shadow "inset 0 0 0 1px var(--border-select-rest)"))
                           (css :border-radius "2px" :width "16px" :height "16px")
                           (if selected? (css :background-color (v :border-accent-blue)) (css :background-color (v :bg-select-rest)))
                           (css :display :flex :align-items :center :justify-content :center))}
         [icon {:icon :check-2-12 :class (cx (css :color (v :fg-on-color)) (when-not selected? (css :opacity 0)))}]]]])))

(defn title-cell
  "Original: Gij."
  [{:keys [item class style]}]
  [masked-text {:mask-right 10 :mask-left 6
                :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1
                                "us-86e79ae0")
                           (if (str/blank? (model/item-label item)) "us-41de6933" "us-68b53c54")
                           (css :flex 1 :align-items :center :cursor :pointer :display :flex :line-height "16px"
                                :padding-block "12px" :margin-left "10px" :padding-left "4px" :width "100%")
                           class)
                :style style}
   [meta/item-icon item {:size 16 :class (cx (css :display :inline) [(css "& svg" {:display :inline})] (css :margin-right "5px"))}]
   [:span (if (<sub ::items/item (:item-id item)) (model/item-label item) "Loading")]])

(defn name-cell
  "Original: Kij (Jij around Gij)."
  [{:keys [item multiselectable? selected? sibling-ids] :as props}]
  [:div {:class (css :display :flex :align-items :center)}
   (when multiselectable?
     [:f> checkbox {:item item :selected? selected? :sibling-ids sibling-ids
                    :class (css :padding-top "16px" :padding-right "12px" :padding-bottom "16px" :padding-left "14px"
                                :margin-right "-12px" :position :relative :z-index 1)}])
   [title-cell props]])

(defn- created-cell
  "Original: Qij."
  [{:keys [item]}]
  [date-cell {:date (created item)}])

(defn- updated-cell
  "Original: ajj."
  [{:keys [item breakpoint]}]
  (when-let [t (updated item)]
    [snacks/time-el {:unix-timestamp t :class date-class}
     (if (= :small breakpoint) (format-date t) (<sub ::snacks/humanize t))]))

(defn- created-by-cell
  "Original: Wjj."
  [{:keys [item] :as props}]
  (when-let [user-id (created-by item)] [avatar-name (assoc props :user-id user-id)]))

(defn- updated-by-cell
  "Original: Xjj."
  [{:keys [item] :as props}]
  (when-let [user-id (updated-by item)] [avatar-name (assoc props :user-id user-id)]))

;; ---------------------------------------------------------------------------
;; Header

(defn- sort-arrow
  "Original: Pdj (Gld/Wld)."
  [{:keys [reversed? class]}]
  [icon {:icon (if reversed? :arrow-up-12 :arrow-down-12) :class (cx (css :display :block) class)}])

(defn- action-button
  "A small button beside a sort heading. Original: Qdj."
  [{:keys [tooltip class on-click style]} & children]
  [common.tooltip/tooltip {:tooltip tooltip :distance 8 :delay 500 :alignment :top}
   (into [:button {:aria-label tooltip
                   :class (cx (css :border-radius "2px" :color (v :fg-subtlest) :cursor :pointer :position :absolute
                                   :right "-24px" :top "50%" :transform "translateY(-50%)")
                              "us-e5542abf us-661a627a"
                              (css :display :flex :align-items :center :justify-content :center)
                              [(css "&:hover" {:background-color (v :bg-subtle)})
                               (css "&:hover" {:box-shadow "0 0 0 1px var(--bg-subtle)"})
                               (css "&:hover" {:color (v :fg-subtle)})]
                              class)
                   :style style
                   :on-click on-click}]
         children)])

(defn- dots
  "Original: cej."
  []
  [:svg {:width 23 :height 24 :viewBox "0 0 23 24" :fill "currentColor"
         :class (css :display :block :color (v :fg-subtle))}
   [:circle {:cx 6.5 :cy 12.5 :r 1.5}]
   [:circle {:cx 11.5 :cy 12.5 :r 1.5}]
   [:circle {:cx 16.5 :cy 12.5 :r 1.5}]])

(defn- sort-options-button
  "Opens the sort dropdown. Original: rej."
  [{:keys [rect on-sort sort-mode fields]}]
  [action-button {:tooltip "Sort options"
                  :class (css :right "-26px")
                  :on-click (fn [e]
                              (context-menu/show! e :fancy.table.sort-dropdown/sort-dropdown
                                                  {:on-sort on-sort :sort-mode sort-mode :fields fields :rect rect
                                                   :position :top-left :vertical-distance -8 :horizontal-distance -13}))}
   [dots]])

(defn- remove-sort-button
  "Original: Ydj."
  [{:keys [active? on-sort default-sort-mode]}]
  (when active?
    [action-button {:tooltip "Remove sort" :on-click (fn [] (on-sort default-sort-mode))}
     [icon {:icon :close-12 :class (css :display :block)}]]))

(defn- sort-button
  "A column heading that sorts by its field. Original: Zdj."
  [{:keys [key fields sort-reversed? default-sort-mode btn-class on-sort btn-style sort-mode action-props]
    reverse-sortable? :reverse-sortable? sortable? :sortable? action* :action*
    :or {reverse-sortable? true sortable? true action* remove-sort-button}}
   & children]
  (let [active? (= key sort-mode)
        label (get-in fields [key :sort-label])
        on-sort (when sortable? on-sort)]
    [:div {:class (css :position :relative :display :flex :align-items :center :width :min-content)}
     [tooltip {:tooltip (when on-sort
                          (cond (and active? reverse-sortable?) "Reverse sort order"
                                label (str "Sort by " (str/lower-case label))
                                :else "Sort"))
               :distance 8 :delay 500 :alignment :top}
      (-> [(if on-sort :button :div)
           {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1
                            "us-86e79ae0")
                       "us-0133cae6"
                       (when on-sort
                         (cx (css :cursor :pointer)
                             [(css "&:hover" {:background-color (v :bg-subtle)})
                              (css "&:hover" {:box-shadow "0 0 0 1px var(--bg-subtle)"})
                              (css "&:hover" {:color (v :fg-base)})]))
                       (css :display :flex :align-items :center :border-radius "2px" :line-height "16px" :margin-left "-8px"
                            :padding-block "4px" :padding-inline "8px" :position :relative :white-space :nowrap)
                       btn-class)
            :style btn-style
            :on-click (fn [] (when on-sort (on-sort key)))}]
          (into children)
          (conj (when (or active? on-sort)
                  [sort-arrow {:reversed? (and active? sort-reversed?)
                               :class (cx (if active? (css :color (v :fg-accent-blue)) (css :color "#0000" "us-ddce4220"))
                                          (when-not active? [(css ".us-0133cae6:hover &" {:color (v :fg-subtlest)})])
                                          (css :margin-left "5px"))}])))]
     (when (and active? action*)
       [:div {:aria-hidden true
              :class (css :width "1px" :background-color (v :border-accent-gray) :border-radius "1px" :height "12px")}])
     (when action*
       [action* (merge {:on-sort on-sort :sort-mode sort-mode :default-sort-mode default-sort-mode :fields fields
                        :active? active?}
                       action-props)])]))

(defn heading
  "A column heading with its label. Original: r7."
  [label]
  (fn [props] [sort-button props label]))

(defn- sort-mode-heading
  "The heading of the grid's single column: the current sort field, with the
  sort options beside it. Original: Bej."
  [{:keys [fields on-sort sort-mode sort-reversed? reverse-sortable?]}]
  (r/with-let [rect (r/atom nil)]
    (let [label (get-in fields [sort-mode :sort-label])
          several? (< 1 (count fields))]
      [resize/observer {:on-resize (fn [entries] (reset! rect (dom/bounding-rect (.-target (aget entries 0)))))}
       [:div
        [sort-button {:sort-label label :key sort-mode :reverse-sortable? reverse-sortable? :fields fields
                      :sort-reversed? sort-reversed? :btn-class (css :margin-right "3px")
                      :action* (when several? sort-options-button) :on-sort on-sort
                      :sortable? (and several? (some? sort-mode)) :sort-mode sort-mode :action-props {:rect @rect}}
         label]]])))

(defn- scroll-parent
  "The nearest scrolling ancestor. Original: Jr."
  [^js el]
  (loop [node (.-parentElement el)]
    (when node
      (let [style (js/getComputedStyle node)]
        (if (or (= node js/document.body)
                (#{"scroll" "auto"} (.-overflowX style))
                (#{"scroll" "auto"} (.-overflowY style)))
          node
          (recur (.-parentElement node)))))))

(defn- overlap? [^js a ^js b]
  (not (or (>= (.-left a) (.-right b)) (<= (.-right a) (.-left b)) (>= (.-top a) (.-bottom b)) (<= (.-bottom a) (.-top b)))))

(defn- stuck-observer
  "Calls `on-change` with whether the sticky header overlaps what follows it,
  as its scroll container scrolls. Original: UGn."
  [{:keys [child-el- on-change]}]
  (let [listening (atom nil)
        stop! (fn [] (when-let [[target f] @listening] (.removeEventListener target "scroll" f) (reset! listening nil)))
        start! (fn []
                 (stop!)
                 (when-let [el @child-el-]
                   (when-let [target (scroll-parent el)]
                     (let [f (fn [_]
                               (on-change (when-let [next (.-nextSibling el)]
                                            (overlap? (.getBoundingClientRect el) (.getBoundingClientRect next)))))]
                       (.addEventListener target "scroll" f)
                       (reset! listening [target f])))))]
    (r/create-class
     {:display-name "stuck-observer"
      :component-did-mount start!
      :component-did-update start!
      :component-will-unmount stop!
      :reagent-render (fn [_ & children] (into [:<>] children))})))

(defn- header
  "Column headings above the items, sticky at the top. Original: kgj (and
  Qbi, which adds the bottom margin and the display mode switch)."
  [{:keys [container-style container-class banner-style columns fields banner-class sort-reversed? default-sort-mode
           on-sort sort-mode gap]}
   & children]
  (r/with-let [stuck? (r/atom false)
               el (atom nil)]
    [stuck-observer {:child-el- el :on-change #(reset! stuck? %)}
     [:div {:class (cx (css :background-color (v :bg-canvas) :padding-inline "24px" :padding-bottom "1px" :top 0 :position :sticky
                            :z-index 3)
                       container-class)
            :style container-style
            :ref #(when % (reset! el %))}
      (-> [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1
                                 "us-86e79ae0")
                            (css :user-select :none :display :grid :align-items :center)
                            (when-not @stuck?
                              (css :border-bottom-color (v :border-subtle) :border-bottom-width "1px" :border-bottom-style :solid))
                            (when @stuck? (css :box-shadow (v :shadow-subtler)))
                            (css :color (v :fg-subtle) :line-height "16px" :height "46px" :position :relative)
                            banner-class)
                 :style (merge {:grid-template-columns (str/join " " (map :grid columns)) :column-gap gap} banner-style)}]
          (into (for [{:keys [key heading* heading-class heading-style] :as column} columns]
                  ^{:key (or key "default")}
                  [:div {:class heading-class :style heading-style}
                   (when heading*
                     [heading* (assoc column :on-sort on-sort :fields fields :sort-mode sort-mode
                                      :default-sort-mode default-sort-mode :sort-reversed? sort-reversed?)])]))
          (into children))]]))

(def ^:private display-modes
  "Original: Mbi."
  [{:label "Grid view" :value :grid :icon :view-as-grid-20 :shortcut ["G"]}
   {:label "List view" :value :list :icon :view-as-list-20 :shortcut ["L"] :tooltip-alignment :top}])

(defn- display-mode-button
  "Original: Jbi."
  [{:keys [label value shortcut tooltip-alignment] ic :icon}]
  (let [active? (= value (<sub ::explorer/display-mode))]
    [tooltip {:tooltip label :alignment (or tooltip-alignment :top) :delay 500 :shortcut shortcut :distance 8}
     [:button {:class (cx (css :border-radius :inherit :color (v :fg-subtle)) [(css "&:hover" {:color (v :fg-base)})]
                          (css :cursor :pointer :padding-block "2px" :padding-inline "6px")
                          (when active?
                            (css :background-color (v :bg-input-rest) :box-shadow "inset 0 0 0 1px var(--border-base)")))
               :type :button
               :role :radio
               :aria-checked active?
               :aria-label (str label ". Shortcut: " (pr-str shortcut))
               :on-click #(flow/dispatch ::explorer/set-display-mode value)}
      [icon {:icon ic :class (cx (when active? (css :color (v :fg-accent-blue))) (css :display :block)) :aria-label label}]]]))

(defn- display-mode-switch
  "The grid/list switch, also bound to the G and L keys. Original: Nbi."
  []
  (r/with-let [label-id (str (gensym "label"))]
    [:div {:class (css :background-color (v :bg-switch-track) :border-radius "4px" :box-shadow "inset 0 0 0 1px var(--border-base)"
                       :display :flex :position :absolute :top "11px" :right 0)
           :role :radiogroup
           :aria-labelledby label-id}
     [:label {:id label-id
              :class (css :white-space :nowrap :clip-path "inset(50%)" :border-style :none :width "1px" :height "1px"
                          :margin "-1px" :padding 0 :position :absolute :overflow :hidden "us-28e93414")}
      "Display mode"]
     [kb/bindings (into {} (for [{:keys [shortcut value]} display-modes]
                             [(str/lower-case (str/join "-" shortcut)) #(flow/dispatch ::explorer/set-display-mode value)]))]
     (for [m display-modes]
       ^{:key (:value m)} [display-mode-button m])]))

(defn items-header
  "Original: Qbi."
  [{:keys [show-display-mode?] :as props}]
  [header (update props :container-style #(merge {:margin-bottom 20} %))
   (when show-display-mode? [display-mode-switch])])

(defn- group-heading
  "Original: Nej."
  [{:keys [group-key sort-mode fields]}]
  (let [heading* (get-in fields [sort-mode :group-heading*])]
    (when (or heading* group-key)
      [:header {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 500
                                :line-height 1.4 "us-966d87ff")
                           (css :line-height "24px" :color (v :fg-subtle) :margin-top "28px" :margin-inline "24px"
                                :margin-bottom "12px"))}
       (if heading* [heading* {:group-key group-key}] group-key)])))

(defn- loading-more
  "Shown below a group that is only partly rendered. Original: $W.$S."
  [{:keys [class]}]
  [:div {:class class}])

;; ---------------------------------------------------------------------------
;; Cards (grid view)

(defn- card-label
  "Original: tHh."
  [{:keys [text icon class]}]
  [:span {:class (cx (css :align-items :flex-start :background-color (v :bg-panel)
                          :border-bottom-color "var(--item-card-border-color,var(--border-subtle))"
                          :border-bottom-width "1px" :border-bottom-style :solid :border-radius "3px 3px 0 0"
                          :color (v :fg-base) :display :flex :overflow :hidden :width "100%")
                     class)}
   [:span {:class (css :padding-top "12px" :padding-right "5px" :padding-bottom "11px" :padding-left "12px")} icon]
   [masked-text {:mask-left 8 :mask-right 24
                 :class (cx "us-86e79ae0"
                            (css :flex-grow 1 :line-height "16px" :margin-left "-8px" :margin-right "16px" :padding-top "14px"
                                 :padding-right "16px" :padding-bottom "13px" :padding-left "8px"))}
    text]])

(defn- board-thumbnail
  "A board's objects as an image. Original: Tbi/Sbi."
  [item]
  (let [id (:item-id item)
        _ (<sub :items.state/parent-children id)
        _ (<sub :color-mode.state/effective-color-mode)
        _ (<sub :account.avatar.state/loaded-avatars)
        _ (board-out/refresh-thumbnail! id)]
    (when-let [url (:url (get @board-out/thumbnails id))]
      [:div {:class (css :background-size :cover "us-276da2af")
             :style {:background-image (str "url(" url ")") :padding-bottom "52.3333%"}}])))

(defn- item-thumbnail
  "The preview of an item in its card. Original: item-thumbnail*. A tabbed
  folder shows its first page (multipage.views.thumbnail: thumbnail-item)."
  [item]
  (case (:item-type item)
    :file (when (= :board (get-in item [:data :file-type])) [board-thumbnail item])
    :multipage (when-let [id (first (<sub ::multipage/page-ids (:item-id item)))]
                 [item-thumbnail (<sub :items.state/item id)])
    nil))

(defn- card-thumbnail
  "Original: vHh."
  [child]
  [:span {:class (css :background-color (v :bg-canvas) :border-bottom-left-radius "3px" :border-bottom-right-radius "3px"
                      :overflow :hidden :position :relative :width "100%" "us-15489daa")
          :style {:aspect-ratio "300 / 157"}}
   child])

(defn- card
  "A card linking to an item, with a thumbnail. Original: dci and $W.zHh
  (wrapper xHh, link yHh). `on-click` :route follows the link."
  [{:keys [item hover- on-click on-shift-click selected? label-class]} & after]
  (let [route (<sub :items.url/labeled-route item)]
    [hoverable {:hover- hover-}
     (into [:div {:class (cx (css :user-select :none)
                             (css :box-shadow (v :shadow-subtle))
                             [(css "&:hover" {:box-shadow (v :shadow-base)})]
                             (css :border-radius "3px" :display :flex :flex-direction :column :justify-content :stretch
                                  :position :relative)
                             [(css "&:hover" {:transform "translateY(-1px)"})])}
            [link {:route (when (= :route on-click) route)
                   :draggable true
                   :data-wc "item-card"
                   :data-arrow-key-focusable true
                   :class (css :border-color "var(--item-card-border-color,var(--border-base))" :border-width "1px"
                               :border-style :solid :border-radius "3px" :display :flex :flex-direction :column
                               :justify-content :stretch :outline-style :none :overflow :hidden)
                   :style (when selected? {"--item-card-border-color" "var(--us-border-accent-blue-3c89738f)"})
                   :on-click (fn [^js e]
                               (cond (and on-shift-click (.-shiftKey e)) (on-shift-click e)
                                     (fn? on-click) (on-click e)))}
             [card-label {:text (let [label (model/item-label item)] (if (str/blank? label) "untitled" label))
                          :icon [meta/item-icon item]
                          :class (cx (if (str/blank? (model/item-label item)) "us-41de6933" "us-68b53c54") label-class)}]
             [card-thumbnail [item-thumbnail item]]]]
           after)]))

(defn- grid-card
  "Original: gci (around bci, the drag wrapper)."
  [{:keys [item sibling-ids allow-multiselect? multiselect-mode? sort-mode]}]
  (r/with-let [hover (r/atom false)]
    (let [pane-id (:pane-id (:pane (react/use-context pane-views/pane-context)))
          multiselectable? (and allow-multiselect? (movable? item))
          selected? (<sub ::multiselect/selected-item? (:item-id item) pane-id)
          show-checkbox? (and multiselectable? (or @hover multiselect-mode?))
          select! (fn [e] (select-click e (:item-id item) sibling-ids pane-id))]
      [nav-items/dnd-item {:item item :draggable? multiselectable? :class (css :padding 0)
                           :context :folder :direction :horizontal :indicator grid-indicator
                           :could-accept-drop? (and multiselectable? (or (nil? sort-mode) (tree/can-parent? item)))
                           :can-accept-drop-f (partial can-accept-drop? sort-mode)
                           :get-multi-item-ids (when selected? (fn [] (vec (flow/sub @flow/app-db ::multiselect/selected-item-ids pane-id))))}
       [card {:item item :hover- hover :selected? selected?
              :on-click (if multiselect-mode? (if multiselectable? select! #(.preventDefault %)) :route)
              :on-shift-click (when multiselectable? select!)
              :label-class (when show-checkbox? (css :padding-right "20px"))}
        (when multiselectable?
          [:f> checkbox {:item item
                         :selected? selected?
                         :sibling-ids sibling-ids
                         :class (cx (css :position :absolute :top 0 :right 0 :width "40px" :height "44px" :padding "10px")
                                    (when-not show-checkbox? (css :visibility :collapse)))}])]])))

(defn- grid
  "Original: ici."
  [{:keys [items breakpoint sibling-ids allow-multiselect? sort-mode]}]
  (let [pane-id (:pane-id (:pane (react/use-context pane-views/pane-context)))
        multiselect-mode? (<sub ::multiselect/multiselect? pane-id)]
    [:div {:class (cx (css :display :grid)
                      (if (= :small breakpoint)
                        (css :grid-template-columns "repeat(auto-fill,minmax(min(200px,100%),1fr))")
                        (css :grid-template-columns "repeat(auto-fill,minmax(min(260px,100%),1fr))"))
                      (css :gap "20px" :padding-inline "24px" :position :relative))}
     (for [item items]
       ^{:key (:item-id item)} [:f> grid-card {:item item :sibling-ids sibling-ids :allow-multiselect? allow-multiselect?
                                               :multiselect-mode? multiselect-mode? :sort-mode sort-mode}])]))

(defn- grid-view
  "Original: mci."
  [{:keys [child-items breakpoint fields sort-mode- sort-reversed?- allow-multiselect?] :as props}]
  (let [sort-mode @sort-mode-
        groups (sorted-groups {:field (get fields sort-mode) :reversed? @sort-reversed?-} child-items)
        n (<sub ::explorer/rendered-items-count)
        sibling-ids (into [] (comp (filter movable?) (map :item-id)) (take-rendered groups n))]
    [:<>
     [items-header (assoc (select-keys props [:columns :fields :on-sort :show-display-mode?])
                          :sort-mode sort-mode :sort-reversed? @sort-reversed?-)]
     (for [[{:keys [key start-index]} group] groups
           :when (< start-index n)
           :let [part (rendered-part group start-index n)]]
       ^{:key (or key "default")}
       [:<>
        [group-heading {:sort-mode sort-mode :fields fields :group-key key}]
        [:f> grid {:items part :breakpoint breakpoint :sibling-ids sibling-ids :allow-multiselect? allow-multiselect?
                   :sort-mode sort-mode}]
        (when (not= (count part) (count group))
          [loading-more {:class (css :height "50px" :margin-top "15px" :margin-bottom "-60px")}])])]))

;; ---------------------------------------------------------------------------
;; Rows (list view)

(defn- row
  "Original: Kpi."
  [{:keys [columns breakpoint item sibling-ids multiselectable? gap]}]
  (let [pane-id (:pane-id (:pane (react/use-context pane-views/pane-context)))
        selected? (when multiselectable? (<sub ::multiselect/selected-item? (:item-id item) pane-id))
        multiselect? (when multiselectable? (<sub ::multiselect/multiselect? pane-id))]
    [link {:class (cx (css :user-select :none)
                      [(css "&:focus-visible" {:outline-color "oklch(67% .184343 301)" :outline-width "2px" :outline-style :solid})
                       (css "&:focus-visible" {:outline-offset "0px"})]
                      (css :align-items :center :background-color (v :bg-panel))
                      (if selected?
                        (css :box-shadow "var(--shadow-subtlest), inset 0 0 0 2px var(--border-accent-blue)")
                        (css :box-shadow (v :shadow-subtlest)))
                      (if selected? (css :border-radius "4px") (css :border-radius "3px"))
                      (css :color :inherit :display :grid)
                      (case gap 20 (css :column-gap "20px") 15 (css :column-gap "15px") (css :column-gap "10px"))
                      (css :overflow :hidden :position :relative :z-index 1)
                      (when multiselect? (css :outline-style :none))
                      (if selected?
                        [(css "&:hover" {:box-shadow "var(--shadow-subtler), inset 0 0 0 2px var(--border-accent-blue)"})
                         (css "&:hover" {:z-index 2})]
                        [(css "&:hover" {:box-shadow (v :shadow-subtler)}) (css "&:hover" {:z-index 2})]))
           :draggable true
           :style {:grid-template-columns (str/join " " (map :grid columns))}
           :route (when-not multiselect? (<sub :items.url/labeled-route item))
           :on-click (fn [e]
                       (when (or (and multiselectable? (.-shiftKey e)) multiselect?)
                         (if multiselectable?
                           (select-click e (:item-id item) sibling-ids pane-id)
                           (do (.preventDefault e) (.stopPropagation e)))))
           :data-arrow-key-focusable true}
     (for [{:keys [key cell* col-class col-style]} (filter :cell* columns)]
       ^{:key (or key "default")}
       [:div {:class col-class :style col-style}
        [cell* {:item item :breakpoint breakpoint :multiselectable? multiselectable? :selected? selected?
                :sibling-ids sibling-ids :multiselect-mode? multiselect?}]])]))

(def row-class
  "Original: $jj."
  (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400 :line-height 1.4 "us-70ae1703"
       :color (v :fg-subtler) :line-height "22px" :padding-inline "24px" :padding-bottom "6px"))

(defn- list-row*
  [{:keys [item allow-multiselect? no-dnd? sort-mode] :as props}]
  (let [pane-id (:pane-id (:pane (react/use-context pane-views/pane-context)))
        draggable? (and (not no-dnd?) allow-multiselect? (movable? item))
        selected? (when draggable? (<sub ::multiselect/selected-item? (:item-id item) pane-id))]
    [nav-items/dnd-item {:item item :draggable? draggable? :class row-class
                         :context :folder :direction :vertical :indicator list-indicator
                         :could-accept-drop? (and draggable? (or (nil? sort-mode) (tree/can-parent? item)))
                         :can-accept-drop-f (partial can-accept-drop? sort-mode)
                         :get-multi-item-ids (when selected? (fn [] (vec (flow/sub @flow/app-db ::multiselect/selected-item-ids pane-id))))}
     [:f> row (assoc props :multiselectable? allow-multiselect?)]]))

(defn list-row
  "Original: Lpi (around bci, the drag wrapper)."
  [props]
  [:f> list-row* props])

(defn- list-view
  "Original: Opi."
  [{:keys [child-items breakpoint fields sort-mode- sort-reversed?- columns allow-multiselect?] :as props}]
  (let [gap (case breakpoint :large 20 :medium 15 10)
        sort-mode @sort-mode-
        groups (sorted-groups {:field (get fields sort-mode) :reversed? @sort-reversed?-} child-items)
        n (<sub ::explorer/rendered-items-count)
        sibling-ids (map :item-id (take-rendered groups n))]
    [:<>
     [items-header (assoc (select-keys props [:columns :fields :on-sort :show-display-mode?])
                          :sort-mode sort-mode :sort-reversed? @sort-reversed?- :gap gap)]
     (for [[{:keys [key start-index]} group] groups
           :when (< start-index n)
           :let [part (rendered-part group start-index n)]]
       ^{:key (or key "default")}
       [:<>
        [group-heading {:sort-mode sort-mode :fields fields :group-key key}]
        (for [item part]
          ^{:key (:item-id item)}
          [list-row {:item item :breakpoint breakpoint :columns columns :sibling-ids sibling-ids :gap gap
                         :allow-multiselect? allow-multiselect? :sort-mode sort-mode}])
        (when (not= (count part) (count group))
          [loading-more {:class (css :height "50px" :margin-top "15px" :margin-bottom "-60px")}])])]))

;; ---------------------------------------------------------------------------
;; Empty state

(def empty-folder-image
  "Original: Jqi."
  {:light "/s/images/folder-empty-2x_9a4f8b8498f18ee231ad9e4b9b89292d.png"
   :dark "/s/images/folder-empty-2x-dark_b2d637277fd4c3ba0495d1fb22daa05d.png"})

(def ^:private key-icons
  "Original: spi."
  {"↵" :shortcut-enter-12 "⌫" :shortcut-backspace-12 "⌘" :shortcut-cmd-12 "⌥" :shortcut-alt-12
   "⬆︎" :shortcut-shift-12 "⇧" :shortcut-shift-12 "⌃" :shortcut-ctrl-12})

(defn- key-chip
  "Original: pij."
  [k]
  [:span {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "12px" :font-weight 500 :line-height 1
                          "us-07b906f9")
                     (css :align-items :center :background-color (v :bg-raised) :border-color (v :border-subtle)
                          :border-width "1px" :border-style :solid :border-radius "4px" :color (v :fg-subtler)
                          :display :inline-flex :height "20px" :justify-content :center :min-width "20px"
                          :padding-inline "4px"))}
   (if-let [ic (key-icons k)] [icon {:icon ic}] k)])

(defn- shortcut-row
  "Original: rij."
  [label keystring]
  [:div {:class (css :align-items :center :display :flex :justify-content :space-between)}
   [:span {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1
                           "us-e5736bec")
                      (css :color (v :fg-subtler)))}
    label]
   [:span {:class (css :align-items :center :display :inline-flex :gap "3px")}
    (for [[i k] (map-indexed vector (common.shortcut/key-labels keystring))]
      ^{:key i} [key-chip k])]])

(defn- sample-offer
  "On an empty My boards page: a way in, the sample board (local.sample)."
  []
  [:div {:style {:display :flex :flex-direction :column :align-items :center :gap "10px" :margin-bottom "23px"}}
   [:div {:class (css :color (v :fg-subtler)) :style {:font-size "14px" :max-width "320px"}}
    "Nothing here yet. Create a board with the + button, import a .boards file from the My boards menu, or look around a board that has one of everything."]
   [button/styled-button {:variant :primary :size :s :data-wc :open-sample-board
                          :on-click #(sample/open!)}
    "Open the sample board"]])

(defn- empty-state
  "Original: Aij. On My boards (`sample?`), also offers the sample board."
  [{:keys [image can-write? sample?] :or {can-write? true}}]
  (let [shortcuts? (and can-write? (not (<sub :red.content-size/mini?)))]
    [:div {:class (css :align-items :center :display :flex :flex-direction :column :height "max(250px,40vh)"
                       :justify-content :flex-end :padding "40px" :text-align :center)}
     [:img {:alt "" :src image :class (css :height "86px" :margin-bottom "23px" :width :auto)}]
     (when (and sample? can-write? (sample/available?)) [sample-offer])
     (when shortcuts?
       [:<>
        [:hr {:class (css :border-top-color (v :border-base) :border-top-width "1px" :border-top-style :solid
                          :margin-bottom "15px" :width "266px")}]
        [:div {:class (css :display :flex :flex-direction :column :gap "15px" :width "181px")}
         (for [[label keystring] [["Create new…" "alt-defmod-n"] ["Search commands" "defmod-k"]]]
           ^{:key label} [shortcut-row label keystring])]])]))

;; ---------------------------------------------------------------------------
;; Columns

(def ^:private grid-columns
  "Original: xqi."
  [{:key :sort-mode :grid "1fr" :heading* sort-mode-heading}])

(defn- small-list-columns
  "Original: zpi."
  [sort-mode]
  (let [cell (case sort-mode (:created :created-by) created-cell (:updated :updated-by) updated-cell nil)]
    [{:key :sort-mode :grid "minmax(0, 1fr)" :cell* name-cell :heading* sort-mode-heading}
     {:key :display-mode :grid (if cell "100px" "8px")
      :heading-class (css :display :flex :justify-content :flex-end) :cell* cell}]))

(defn- columns
  "The columns for the display mode and width. Original: yqi."
  [folder breakpoint sort-mode]
  (cond
    (not= :list (<sub ::explorer/display-mode)) grid-columns
    (= :small breakpoint) (small-list-columns sort-mode)
    :else [{:key :name :grid "minmax(0, 1fr)" :heading* (heading "Name") :cell* name-cell}
           {:key :created :grid "96px" :heading* (heading "Created") :cell* created-cell}
           {:key :created-by :grid (if (= :large breakpoint) "150px" "100px") :heading* (heading "By") :cell* created-by-cell}
           {:key :updated :grid "100px" :heading* (heading "Modified") :cell* updated-cell}
           {:key :updated-by :grid (if (= :large breakpoint) "200px" "150px") :heading* (heading "By") :cell* updated-by-cell}]))

(def ^:private sizes
  "Original: qqi."
  [[:large 1000] [:medium 700] [:small 0]])

(defn- breakpoint-container
  "Renders its children once the width is known. Original: vkj."
  [{:keys [class breakpoint-]} & children]
  [resize/observer {:on-resize (fn [entries]
                                 (let [w (.. (aget entries 0) -contentRect -width)
                                       bp (some (fn [[k size]] (when (> w size) k)) sizes)]
                                   (when (and bp (not= bp @breakpoint-)) (reset! breakpoint- bp))))}
   (into [:div {:class class}] (when @breakpoint- children))])

(defn- listed?
  "Original: Sai."
  [item]
  (and item (not (get-in item [:data :removed])) (not (:deleted item))))

(defn- folder-commands*
  "The view, sort, search and selection commands of a folder page. Original:
  Xpi, eqi, gqi and jqi."
  [parent]
  (let [pane-id (:pane-id (:pane (react/use-context pane-views/pane-context)))
        parent-id (:item-id parent)
        display-mode (<sub ::explorer/display-mode)
        sort-mode (<sub ::explorer/sort-mode parent)
        sort-by (fn [id title mode]
                  {:id id :title title :icon :sort-by-20 :category :view
                   :on-invoke-event [::explorer/set-sort-mode parent mode]})
        all-selected? (<sub ::multiselect/all-items-selected? parent-id pane-id)]
    [registry/commands
     [{:id :view-grid :title "Grid view" :icon :view-as-grid-20 :category :view :disabled? (= :grid display-mode)
       :on-invoke-event [::explorer/set-display-mode :grid]}
      {:id :view-list :title "List view" :icon :view-as-list-20 :category :view :disabled? (= :list display-mode)
       :on-invoke-event [::explorer/set-display-mode :list]}
      (sort-by :sort-by-name "Sort by name" :name)
      (sort-by :sort-by-created "Sort by date created" :created)
      (sort-by :sort-by-modified "Sort by date modified" :updated)
      (sort-by :sort-by-creator "Sort by creator" :created-by)
      (sort-by :sort-by-modifier "Sort by modifier" :updated-by)
      {:id :invert-sort :title "Invert sort order" :icon :arrow-switch-horizontal-20 :category :view
       :on-invoke-event [::explorer/set-sort-mode parent sort-mode]}
      {:id :find-in-folder :title (str "Search in " (<sub :search.state.combined-menu/scope-label parent) "…")
       :icon :search-20 :aliases ["find"] :category :file
       :on-invoke-event [:search.state.combined-menu/open-folder-search parent-id]}
      {:id :delete-selected :title "Delete selected" :icon :delete-outline-20 :category :edit
       :hidden? (not (<sub ::multiselect/can-delete? pane-id))
       :on-invoke-event [::multiselect/delete-selected-items parent-id pane-id]}
      {:id :select-all :title (if all-selected? "Clear selection" "Select all")
       :icon (if all-selected? :close-20 :check-square-outline-20) :category :edit
       :disabled? (empty? (<sub ::multiselect/all-selectable-item-ids parent-id))
       :on-invoke-event (if all-selected?
                          [::multiselect/clear-selection pane-id]
                          [::multiselect/select-all parent-id pane-id])}]]))

(defn- folder-commands [parent] [:f> folder-commands* parent])

(defn items
  "A folder's items. Original: sqi."
  [{:keys [parent class style items fields on-sort sort-mode- sort-reversed?- allow-multiselect? display-mode empty-image]}]
  (r/with-let [breakpoint- (r/atom nil)]
    ;; The upgrade callout for viewers (Bij,
    ;; :workspace.state.role/show-upgrade-to-edit-folder-callout?) needs
    ;; workspace roles; locally everyone edits.
    (let [child-items (filterv listed? items)
          show-display-mode? (nil? display-mode)
          display-mode (or display-mode (<sub ::explorer/display-mode))
          props {:breakpoint @breakpoint- :sort-reversed?- sort-reversed?- :sort-mode- sort-mode- :child-items child-items
                 :fields fields :allow-multiselect? allow-multiselect? :on-sort on-sort :show-display-mode? show-display-mode?
                 :columns (columns parent @breakpoint- @sort-mode-)}]
      [:<>
       (when parent [folder-commands parent])
       [breakpoint-container {:breakpoint- breakpoint- :class (cx (css :position :relative :z-index 0) class) :style style}
        (cond
          (and (empty? items) empty-image)
          [empty-state {:image empty-image :can-write? (= :readwrite (:access parent))
                        :sample? (= :section (:item-type parent))}]
          (= :list display-mode) [list-view props]
          :else [grid-view props])]])))

(defn folder-items
  "The items of `folder`, sorted as its user item says. Original: the sqi
  call in IPi (with Qpi, Rpi and US)."
  [{:keys [folder class allow-multiselect?]}]
  (let [ids (<sub :items.state.tree/ordered-child-ids (:item-id folder))]
    [items {:parent folder
            :items (mapv #(<sub ::items/item %) ids)
            :fields fields
            :on-sort #(flow/dispatch ::explorer/set-sort-mode folder %)
            :sort-mode- (flow/subscribe ::explorer/sort-mode folder)
            :sort-reversed?- (flow/subscribe ::explorer/sort-reversed? folder)
            :allow-multiselect? allow-multiselect?
            :empty-image (get empty-folder-image (<sub :color-mode.state/effective-color-mode) (:light empty-folder-image))
            :class class}]))
