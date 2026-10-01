(ns folder.views.grid
  "A folder's items as cards grouped by date, below a sort header with the
  grid/list switch. Original: sqi (main.js:349495), mci/ici/gci (347185-347330),
  the header kgj/Qbi/Bej/Zdj (346700-347050, 504600-505000), the display mode
  switch Nbi/Jbi/Mbi, and the card zHh (items.views.card, 333560-333660)."
  (:require [common.hover :refer [hoverable]]
            [common.icon :refer [icon]]
            [common.link :refer [link]]
            [common.masked-text :refer [masked-text]]
            [common.resize :as resize]
            [common.tooltip :refer [tooltip]]
            [goog.date :as gdate]
            [items.explorer.state :as explorer]
            [items.model :as model]
            [items.state :as items]
            [items.url]
            [items.views.meta :as meta]
            [navbar.views.items :as nav-items]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :refer [<sub]]))

;; ---------------------------------------------------------------------------
;; Sort fields

(defn- created-ms [item] (some-> (:created item) .valueOf))

(defn- start-of-day [^js date]
  (doto (gdate/DateTime. (.getFullYear date) (.getMonth date) (.getDate date))))

(defn- date-group
  "Original: OGn."
  ([ms] (date-group ms (gdate/DateTime.)))
  ([ms ^js now]
   (let [days-ago #(.valueOf (doto (.clone now) (.add (gdate/Interval. 0 0 (- %)))))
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

(def ^:private fields
  "The sort fields of a folder. Original: Lnj (Knj without the people fields).
  TODO(port): name, created-by, updated, updated-by and manual sorting."
  {:created {:sort-label "Date created" :group-heading date-headings
             :item-sort-fn #(sort-by created-ms > %)
             :group-fn #(group-by (comp date-group created-ms) %)
             :group-sort-fn #(sort-by (comp created-ms first second) > %)}})

(defn- sorted-groups
  "[[{:key k :start-index i} items] …]. Original: ofj and Xej."
  [{:keys [item-sort-fn group-fn group-sort-fn]} items]
  (let [groups (group-sort-fn (group-fn (item-sort-fn items)))]
    (first (reduce (fn [[out i] [k xs]] [(conj out [{:start-index i :key k} xs]) (+ i (count xs))])
                   [[] 0] groups))))

;; ---------------------------------------------------------------------------
;; Header

(defn- sort-arrow
  "Original: Pdj (Gld/Wld)."
  [{:keys [reversed? class]}]
  [icon {:icon (if reversed? :arrow-up-12 :arrow-down-12) :class (cx (css :display :block) class)}])

(defn- sort-options-button
  "Original: rej (Qdj and the dots cej)."
  []
  ;; TODO(port): the sort dropdown (:fancy.table.sort-dropdown/sort-dropdown).
  [tooltip {:tooltip "Sort options" :distance 8 :delay 500 :alignment :top}
   [:button {:aria-label "Sort options"
             :class (cx (css :border-radius "2px" :color (v :fg-subtlest) :cursor :pointer :position :absolute :top "50%"
                             :transform "translateY(-50%)")
                        "us-e5542abf us-661a627a"
                        (css :display :flex :align-items :center :justify-content :center)
                        [(css "&:hover" {:background-color (v :bg-subtle)})
                         (css "&:hover" {:box-shadow "0 0 0 1px var(--bg-subtle)"})
                         (css "&:hover" {:color (v :fg-subtle)})]
                        (css :right "-26px"))
             :on-click (fn [] nil)}
    [:svg {:width 23 :height 24 :viewBox "0 0 23 24" :fill "currentColor"
           :class (css :display :block :color (v :fg-subtle))}
     [:circle {:cx 6.5 :cy 12.5 :r 1.5}]
     [:circle {:cx 11.5 :cy 12.5 :r 1.5}]
     [:circle {:cx 16.5 :cy 12.5 :r 1.5}]]]])

(defn- sort-button
  "Original: Zdj, for the sort-mode column (Bej)."
  [{:keys [sort-mode sort-reversed?]}]
  (let [label (get-in fields [sort-mode :sort-label])]
    ;; TODO(port): :on-sort (Rpi) reverses or changes the sort mode.
    [:div
     [:div {:class (css :position :relative :display :flex :align-items :center :width :min-content)}
      [tooltip {:tooltip (str "Sort by " (.toLowerCase label)) :distance 8 :delay 500 :alignment :top}
       [:button {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500
                                 :line-height 1 "us-86e79ae0")
                            "us-0133cae6"
                            (cx (css :cursor :pointer)
                                [(css "&:hover" {:background-color (v :bg-subtle)})
                                 (css "&:hover" {:box-shadow "0 0 0 1px var(--bg-subtle)"})
                                 (css "&:hover" {:color (v :fg-base)})])
                            (css :display :flex :align-items :center :border-radius "2px" :line-height "16px"
                                 :margin-left "-8px" :padding-block "4px" :padding-inline "8px" :position :relative
                                 :white-space :nowrap)
                            (css :margin-right "3px"))
                 :on-click (fn [] nil)}
        label
        [sort-arrow {:reversed? sort-reversed? :class (cx (css :color (v :fg-accent-blue)) (css :margin-left "5px"))}]]]
      [:div {:aria-hidden true
             :class (css :width "1px" :background-color (v :border-accent-gray) :border-radius "1px" :height "12px")}]
      [sort-options-button]]]))

(def ^:private display-modes
  "Original: Mbi."
  [{:label "Grid view" :value :grid :icon :view-as-grid-20 :shortcut ["G"]}
   {:label "List view" :value :list :icon :view-as-list-20 :shortcut ["L"] :tooltip-alignment :top}])

(defn- display-mode-button
  "Original: Jbi."
  [{:keys [label value shortcut tooltip-alignment] ic :icon} mode]
  (let [active? (= value mode)]
    [tooltip {:tooltip label :alignment (or tooltip-alignment :top) :delay 500 :shortcut shortcut :distance 8}
     [:button {:class (cx (css :border-radius :inherit :color (v :fg-subtle)) [(css "&:hover" {:color (v :fg-base)})]
                          (css :cursor :pointer :padding-block "2px" :padding-inline "6px")
                          (when active?
                            (css :background-color (v :bg-input-rest) :box-shadow "inset 0 0 0 1px var(--border-base)")))
               :type :button
               :role :radio
               :aria-checked active?
               :aria-label (str label ". Shortcut: " (pr-str shortcut))
               ;; TODO(port): :items.explorer.state/set-display-mode (and the G / L keys).
               :on-click (fn [] nil)}
      [icon {:icon ic :class (cx (when active? (css :color (v :fg-accent-blue))) (css :display :block)) :aria-label label}]]]))

(defn- display-mode-switch
  "Original: Nbi."
  [mode]
  (r/with-let [label-id (str (gensym "label"))]
    [:div {:class (css :background-color (v :bg-switch-track) :border-radius "4px" :box-shadow "inset 0 0 0 1px var(--border-base)"
                       :display :flex :position :absolute :top "11px" :right 0)
           :role :radiogroup
           :aria-labelledby label-id}
     [:label {:id label-id
              :class (css :white-space :nowrap :clip-path "inset(50%)" :border-style :none :width "1px" :height "1px"
                          :margin "-1px" :padding 0 :position :absolute :overflow :hidden "us-28e93414")}
      "Display mode"]
     (for [m display-modes]
       ^{:key (:value m)} [display-mode-button m mode])]))

(defn- header
  "Original: Qbi around kgj, with the single grid column xqi."
  [{:keys [sort-mode sort-reversed? display-mode]}]
  ;; TODO(port): the stuck shadow (UGn observes scrolling and swaps the bottom
  ;; border for a shadow once the header sticks).
  [:div {:class (css :background-color (v :bg-canvas) :padding-inline "24px" :padding-bottom "1px" :top 0 :position :sticky
                     :z-index 3)
         :style {:margin-bottom 20}}
   [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1
                          "us-86e79ae0")
                     (css :user-select :none :display :grid :align-items :center)
                     (css :border-bottom-color (v :border-subtle) :border-bottom-width "1px" :border-bottom-style :solid)
                     (css :color (v :fg-subtle) :line-height "16px" :height "46px" :position :relative))
          :style {:grid-template-columns "1fr"}}
    ^{:key :sort-mode} [:div [sort-button {:sort-mode sort-mode :sort-reversed? sort-reversed?}]]
    [display-mode-switch display-mode]]])

;; ---------------------------------------------------------------------------
;; Cards

(defn- checkbox
  "Original: $ai."
  [{:keys [item selected? class]}]
  (r/with-let [hover (r/atom false)]
    [hoverable {:hover- hover}
     ;; TODO(port): multiselect (Uai, :folder.multiselect.state/*).
     [:button {:role :checkbox
               :aria-checked (boolean selected?)
               :aria-label (str "Select " (model/item-label item))
               :class (cx (css :cursor :pointer) class)
               :on-click (fn [] nil)}
      [:span {:class (cx (cond selected? (css :box-shadow "inset 0 0 0 1px var(--border-accent-blue)")
                               @hover (css :box-shadow "inset 0 0 0 1px var(--border-select-hover)")
                               :else (css :box-shadow "inset 0 0 0 1px var(--border-select-rest)"))
                         (css :border-radius "2px" :width "16px" :height "16px")
                         (if selected? (css :background-color (v :border-accent-blue)) (css :background-color (v :bg-select-rest)))
                         (css :display :flex :align-items :center :justify-content :center))}
       [icon {:icon :check-2-12 :class (cx (css :color (v :fg-on-color)) (when-not selected? (css :opacity 0)))}]]]]))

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

(defn- card-thumbnail
  "Original: vHh."
  [child]
  [:span {:class (css :background-color (v :bg-canvas) :border-bottom-left-radius "3px" :border-bottom-right-radius "3px"
                      :overflow :hidden :position :relative :width "100%" "us-15489daa")
          :style {:aspect-ratio "300 / 157"}}
   child])

(defn- card
  "A card linking to an item, with a thumbnail. Original: dci and $W.zHh
  (wrapper xHh, link yHh)."
  [{:keys [item hover-] :as props} & after]
  (let [route (<sub :items.url/labeled-route item)]
    [hoverable {:hover- hover-}
     (into [:div {:class (cx (css :user-select :none)
                             (css :box-shadow (v :shadow-subtle))
                             [(css "&:hover" {:box-shadow (v :shadow-base)})]
                             (css :border-radius "3px" :display :flex :flex-direction :column :justify-content :stretch
                                  :position :relative)
                             [(css "&:hover" {:transform "translateY(-1px)"})])}
            [link {:route route
                   :draggable true
                   :data-wc "item-card"
                   :data-arrow-key-focusable true
                   :class (css :border-color "var(--item-card-border-color,var(--border-base))" :border-width "1px"
                               :border-style :solid :border-radius "3px" :display :flex :flex-direction :column
                               :justify-content :stretch :outline-style :none :overflow :hidden)}
             [card-label {:text (model/item-label item) :icon [meta/item-icon item] :class (:label-class props)}]
             ;; TODO(port): the board thumbnail (Tbi/Sbi) renders the board to an
             ;; image (FRf in the local adapter); no image export is ported yet.
             [card-thumbnail nil]]]
           after)]))

(defn- grid-card
  "Original: gci (around bci, the drag wrapper)."
  [{:keys [item]}]
  (r/with-let [hover (r/atom false)]
    [nav-items/dnd-item {:item item :draggable? true :class (css :padding 0)}
     [card {:item item :hover- hover}
      [checkbox {:item item
                 :selected? false
                 :class (cx (css :position :absolute :top 0 :right 0 :width "40px" :height "44px" :padding "10px")
                            (css :visibility :collapse))}]]]))

(defn- grid
  "Original: ici."
  [{:keys [items breakpoint]}]
  [:div {:class (cx (css :display :grid)
                    (if (= :small breakpoint)
                      (css :grid-template-columns "repeat(auto-fill,minmax(min(200px,100%),1fr))")
                      (css :grid-template-columns "repeat(auto-fill,minmax(min(260px,100%),1fr))"))
                    (css :gap "20px" :padding-inline "24px" :position :relative))}
   (for [item items]
     ^{:key (:item-id item)} [grid-card {:item item}])])

(defn- group-heading
  "Original: Nej."
  [{:keys [group-key sort-mode]}]
  (let [heading (get-in fields [sort-mode :group-heading])
        text (if heading (get heading group-key) group-key)]
    (when text
      [:header {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 500
                                :line-height 1.4 "us-966d87ff")
                           (css :line-height "24px" :color (v :fg-subtle) :margin-top "28px" :margin-inline "24px"
                                :margin-bottom "12px"))}
       text])))

(defn- grid-view
  "Original: mci."
  [{:keys [items breakpoint sort-mode sort-reversed? display-mode]}]
  ;; TODO(port): rendering in batches (:items.explorer.state/rendered-items-count).
  [:<>
   [header {:sort-mode sort-mode :sort-reversed? sort-reversed? :display-mode display-mode}]
   (for [[{:keys [key]} group] (sorted-groups (get fields sort-mode (:created fields)) items)]
     ^{:key (or key "default")}
     [:<>
      [group-heading {:sort-mode sort-mode :group-key key}]
      [grid {:items group :breakpoint breakpoint}]])])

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

(defn- listed? [item]
  (and (not (get-in item [:data :removed])) (not (:deleted item))))

(defn items
  "Original: sqi."
  [{:keys [parent class]}]
  (r/with-let [breakpoint- (r/atom nil)]
    ;; TODO(port): the folder's commands (Xpi, gqi, eqi, jqi), the list view
    ;; (Opi), the empty state (Aij/Bij), and sort modes other than :created.
    (let [id (:item-id parent)
          children (filter listed? (vals (<sub ::items/parent-children id)))]
      [breakpoint-container {:breakpoint- breakpoint- :class (cx (css :position :relative :z-index 0) class)}
       [grid-view {:items children :breakpoint @breakpoint- :sort-mode (<sub ::explorer/sort-mode id)
                   :sort-reversed? (<sub ::explorer/sort-reversed? id) :display-mode (<sub ::explorer/display-mode)}]])))
