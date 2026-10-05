(ns items.views.copy-move
  "The destination picker of Move to… and Copy to…: a search field, the
  workspace, and a tree of the places an item can go. Original:
  items.views.copy-move (X3h-l5h, main.js:344038-344540, 503591-503830).

  The search results (Z4h, N4h) come from the server's search, which the
  local host doesn't answer; typing in the field shows no results. The
  original's Teams (s4h) and pinlist sections (H4h, I4h) are hosted
  features, and the bridge leaves Teams out as well."
  (:require [board.contextbar.views.controls :as controls]
            [clojure.string :as str]
            [common.elevated :as elevated]
            [common.fancy-input :refer [fancy-input]]
            [common.hover :refer [hoverable]]
            [common.icon :refer [icon]]
            [common.select :refer [select]]
            [items.model :as model]
            [items.model.tree :as tree]
            [items.recent.state]
            [items.state]
            [items.state.access :as access]
            [items.state.copy-move :as cm]
            [items.state.tree]
            [items.sync.state]
            [items.views.meta :as meta]
            [search.state]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]))

(def ^:private section-title-class
  "Original: i7i."
  (cx (css :text-transform :uppercase :letter-spacing "1.2px" :font-family "Dinsical,system-ui,sans-serif"
           :font-size "15px" :font-weight 700 :line-height 1.2 "us-d0054f8c")
      (css :color (v :fg-subtler-elevated))
      (css :line-height "20px")
      (css :letter-spacing "1px")
      (css :padding-left "4px")))

(def ^:private item-icon-class
  "Original: U6i."
  (cx (css :margin-block "7px") (css :margin-left "2px") (css :margin-right "3px") (css :width "20px") (css :height "20px" "us-5ce2841a")
      (css :flex-shrink 0)))

(defn- prevent-default [^js e] (.preventDefault e))
(defn- stop-propagation [^js e] (.stopPropagation e))

;; ---------------------------------------------------------------------------
;; Rows

(defn- expander
  "Original: f4h."
  [{:keys [action? selected? empty? parent-hover? nav-key]}]
  (r/with-let [hover- (r/atom false)]
    (let [expanded? (<sub ::cm/expanded? nav-key)
          highlight? (or @hover- (and (not action?) (or selected? parent-hover?)))]
      [hoverable {:hover- hover-}
       [:button {:class (cx (css :padding-block "7px" :padding-left "4px" :margin-left "-5px" :flex-shrink 0)
                            (when empty? (css :pointer-events :none))
                            (when-not empty? (css :cursor :pointer))
                            (css :position :relative))
                 :aria-label "View children"
                 :aria-expanded expanded?
                 :on-mouse-down prevent-default
                 :on-click (fn [e] (flow/dispatch ::cm/toggle nav-key) (stop-propagation e))
                 :disabled empty?}
        (when highlight?
          [:div {:class (css :position :absolute :left "5px" :top "9px" :width "17px" :height "17px" :border-radius "1px"
                             :background-color (v :bg-shortcut-elevated) "us-b9585639")}])
        (if empty?
          [icon {:icon :nav-no-children-20 :color :currentColor :class (css :opacity ".3")}]
          [icon {:icon :nav-expand-20
                 :class (cx (css :color (v :fg-base-elevated) :transition "transform 50ms")
                            (if expanded?
                              (css :transform "rotate(90deg)translate(1px)")
                              (css :transform "rotate(0)")))}])]])))

(defn- row
  "A row of the tree, with its children below it while expanded. Original: k4h."
  [{:keys [nav-key title-class title-style section-id empty? on-close item-id icon-props title on-click style class
           icon* action]}
   & children]
  (r/with-let [hover- (r/atom false)]
    (let [nav-key (or nav-key (str section-id "-" item-id))
          selected? (<sub ::cm/selected-element? nav-key)
          expanded? (<sub ::cm/expanded? nav-key)
          highlighted? (if action selected? action)]
      [:div {:class (css :position :relative)}
       [hoverable {:hover- hover-}
        [:div {:role :option
               :data-section section-id
               :data-item (some-> item-id str)
               :aria-expanded expanded?
               :data-action (boolean action)
               :on-mouse-down prevent-default
               :on-click (fn [e]
                           (stop-propagation e)
                           (if on-click
                             (do (when on-close (on-close)) (on-click e))
                             (flow/dispatch ::cm/toggle nav-key)))
               :style style
               :data-nav nav-key
               :id nav-key
               :class (cx (css :align-items :flex-start)
                          (css :border-radius "2px")
                          (when (or action (not empty?)) (css :cursor :pointer))
                          (css :display :flex)
                          (css :padding-inline "5px")
                          (css :line-height "18px")
                          (css :font-weight 500)
                          (css :position :relative)
                          (css :overflow :hidden)
                          (when highlighted?
                            (cx (css :background-color (v :bg-menu-item-elevated-hover))
                                (css :box-shadow "inset 0 0 0 1px var(--border-subtle-elevated)")))
                          class)
               :on-mouse-over (fn [^js e] (flow/dispatch ::cm/select-item (cm/element-data (.-currentTarget e))))
               :aria-label title
               :aria-selected selected?}
         [expander {:action? (some? action) :selected? selected? :parent-hover? @hover- :empty? empty?
                    :nav-key nav-key}]
         (when icon* [icon* icon-props])
         [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500
                                :line-height 1 "us-86e79ae0")
                           (css :flex-grow 1)
                           (css :padding-block "8px")
                           (css :padding-right "10px")
                           (css :padding-left "2px")
                           (css :overflow :hidden :text-overflow :ellipsis :white-space :nowrap
                                "us-dae0b73e us-7abbff65 us-bc32e561")
                           title-class)
                :style title-style}
          title]]]
       (when expanded?
         (into [:div {:role :group :class (css :display :flex :margin-left "15px" :flex-direction :column)}]
               children))])))

(defn- item-icon
  "Original: i4h."
  [{:keys [icon-name color]}]
  (when icon-name
    [meta/icon-frame {:icon-name icon-name :color color :size 16 :class item-icon-class}]))

(flow/reg-sub ::no-subparents?
              (fn [db parent-id pred]
                ;; Original: :items.state.tree.sync/no-subparents? (l4h).
                (let [pred (or pred (constantly true))]
                  (and (flow/sub db :items.state/children-loaded? parent-id)
                       (not-any? #(and (pred %) (tree/can-parent? %)
                                       (not (:deleted %)) (not (get-in % [:data :removed])))
                                 (vals (items.state/children db parent-id)))))))

(declare entry)

(defn- children
  "Original: a4h. (Loading a parent's children on demand, JY, doesn't apply
  locally.)"
  [workspace item opts]
  (let [item-id (:item-id item)]
    (when (<sub :items.state/children-loaded? item-id)
      [:<>
       (for [child-id (<sub :items.state.tree/ordered-child-ids item-id)]
         ^{:key child-id} [entry workspace (<sub :items.state/item item-id child-id) opts])])))

(defmulti item-entry*
  "The row for an item, by item type. Original: item-entry* (n4h)."
  (fn [_workspace item _opts] (:item-type item)))

(defn- item-row [workspace item {:keys [action parent-filter] :as opts}]
  [row (assoc opts
              :title (meta/display-label item)
              :on-click (fn [e] (action item workspace e))
              :item-id (:item-id item)
              :icon* item-icon
              :icon-props {:icon-name (meta/default-icon-name item) :color (meta/icon-color item)}
              :empty? (<sub ::no-subparents? (:item-id item) parent-filter))
   [children workspace item opts]])

(defmethod item-entry* :default [workspace item opts] [item-row workspace item opts])
;; Original: n4h :folder. Library folders (m4h) aren't ported.
(defmethod item-entry* :folder [workspace item opts] [item-row workspace item opts])
(defmethod item-entry* :multipage [workspace item opts] [item-row workspace item opts])

;; Original: n4h :section. Sections other than the private one show a lock.
(defmethod item-entry* :section [workspace item {:keys [action section-id on-close parent-filter] :as opts}]
  [row (merge {:item-id (:item-id item) :section-id section-id :title (model/item-label item)
               :on-click (fn [e] (action item workspace e))
               :action action :on-close on-close
               :empty? (<sub ::no-subparents? (:item-id item) parent-filter)}
              {:title-class section-title-class})
   [children workspace item opts]])

(defn- entry
  "An item's row, when it can hold the item being placed. Original: Y3h."
  [workspace item {:keys [exclude-parent-ids parent-filter] :as opts}]
  (when (and item
             (tree/can-parent? item)
             (not (contains? exclude-parent-ids (:item-id item)))
             (parent-filter item))
    [item-entry* workspace item opts]))

(defn- entries
  "Original: t4h."
  [workspace items opts]
  [:<> (for [item items] ^{:key (:item-id item)} [entry workspace item opts])])

;; ---------------------------------------------------------------------------
;; Sections

(defn- recents-section
  "Original: G4h."
  [{:keys [workspace on-close]} & children]
  (into [row {:workspace workspace :empty? false :section-id "recents" :on-close on-close :item-id "recents"
              :title "Recent" :nav-key "recents" :title-class section-title-class}]
        children))

(defn- private-section
  "The workspace's own boards. Original: J4h."
  [{:keys [workspace empty? action on-close]} & children]
  (let [section-id (:private-section-id workspace)]
    (into [row {:workspace workspace :empty? empty? :section-id section-id :on-close on-close :item-id section-id
                :on-click (fn [e] (action @(flow/subscribe :items.state/item section-id) workspace e))
                :title (model/item-label @(flow/subscribe :items.state/item section-id))
                :action action :nav-key "private" :title-class section-title-class}]
          children)))

(defn- filtered-items
  "Original: v4h."
  [parent-id pred ids]
  (doall (not-empty (filter pred (map #(if parent-id (<sub :items.state/item parent-id %) (<sub :items.state/item %))
                                      ids)))))

(defn show-on-top?
  "Original: z4h."
  [item]
  (and item (or (= :file (:item-type item))
                (and (#{:folder :multipage} (:item-type item))
                     (not= :library (get-in item [:data :folder-type]))))))

(defn- ensure-loaded!
  "Original: u4h."
  [parent-id]
  (when-not (flow/sub @flow/app-db :items.state/children-loaded? parent-id)
    (flow/dispatch :items.sync.state/ensure-items {:parent-id parent-id})))

(defn- load-workspace!
  "What showing the workspace needs: its sections' items, and its recent
  items. Original: y4h. (The favorites and guest pinlists, and the teams'
  items, don't exist locally.)"
  [workspace]
  (ensure-loaded! (:private-section-id workspace))
  (flow/dispatch :items.recent.state/fetch-recent-items (:workspace-id workspace))
  (ensure-loaded! (:shared-section-id workspace)))

(defn- workspace-tree
  "Original: K4h."
  [workspace {:keys [action exclude-private-section? parent-filter show-on-top on-close] :as opts}]
  (r/with-let [_ (load-workspace! workspace)]
    (let [section-id (:private-section-id workspace)
          private-items (filtered-items section-id parent-filter (<sub :items.state.tree/ordered-child-ids section-id))
          recents (doall (not-empty (filter parent-filter
                                            (<sub :items.recent.state/recent-items-item-explorer 20 :file))))]
      (when (or private-items recents show-on-top)
        [:div {:class (css :margin "5px") :role :listbox}
         [:div {:class (cx (css :margin-inline "5px") (css :margin-top "10px"))}
          (when (show-on-top? show-on-top)
            [entry workspace show-on-top
             (assoc opts
                    :section-id (str "show-on-top-" (:item-id show-on-top))
                    :parent-filter (fn [item] (or (= (:item-id show-on-top) (:item-id item)) (parent-filter item))))])
          (when recents
            [recents-section {:workspace workspace :on-close on-close}
             [entries workspace recents (assoc opts :section-id "recents")]])
          (when-not exclude-private-section?
            [private-section {:action action :empty? (empty? private-items) :workspace workspace :on-close on-close}
             [entries workspace private-items opts]])]]))))

(defn- tree-with-filters
  "Original: M4h."
  [{:keys [show-on-top parent-filter workspace readwrite-only?] :as opts}]
  [workspace-tree workspace
   (assoc opts :parent-filter (fn [item]
                                (and (or (not show-on-top) (not= (:item-id item) (:item-id show-on-top)))
                                     (or (not readwrite-only?) (access/readwrite? item))
                                     (parent-filter item))))])

;; ---------------------------------------------------------------------------
;; Header

(defn- on-key-down
  "Original: U4h."
  [{:keys [action-f selected-workspace-id- on-esc on-close search-text-]} ^js e]
  (let [searching? (not (str/blank? @search-text-))]
    (case (.-key e)
      "Enter" (if-let [target (when (and (not searching?) @(flow/subscribe ::cm/selected-action?))
                                @(flow/subscribe ::cm/selected-item))]
                (do (action-f target @(flow/subscribe :workspace.state.get/workspace @selected-workspace-id-) e)
                    (when on-close (on-close)))
                (when-let [nav-key @(flow/subscribe ::cm/selected-nav-key)]
                  (flow/dispatch ::cm/toggle nav-key)))
      "ArrowDown" (do (prevent-default e) (when-not searching? (flow/dispatch ::cm/select-next-item)))
      "ArrowUp" (do (prevent-default e) (when-not searching? (flow/dispatch ::cm/select-prev-item)))
      "ArrowLeft" (when-not searching?
                    (prevent-default e)
                    (flow/dispatch ::cm/collapse @(flow/subscribe ::cm/selected-nav-key)))
      "ArrowRight" (when-not searching?
                     (prevent-default e)
                     (flow/dispatch ::cm/expand @(flow/subscribe ::cm/selected-nav-key)))
      "Escape" (do (when on-esc (on-esc)) (when on-close (on-close)))
      nil)
    (stop-propagation e)))

(defn- search-field
  "Original: Y4h."
  [{:keys [id-root title search-text-] :as props}]
  [:div {:class (css :flex-grow 1 :width 0)}
   [fancy-input {:auto-focus true
                 :max-length 512
                 :placeholder (str title "...")
                 :variant :search
                 :aria-expanded true
                 :value @search-text-
                 :aria-controls (str id-root "-results")
                 :on-paste stop-propagation
                 :on-cut stop-propagation
                 :on-copy stop-propagation
                 :aria-activedescendant (<sub ::cm/selected-nav-key)
                 :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 500
                                 :line-height 1 "us-4dbaa50b")
                            (css :height "40px" :padding-block "10px" :padding-inline "20px" :line-height "20px"
                                 :background-color "#0000" :box-shadow :none))
                 :spell-check false
                 :on-change (fn [^js e]
                              (reset! search-text- (.. e -target -value))
                              (flow/dispatch :search.state/set-search-text (.. e -target -value)))
                 :on-key-down #(on-key-down props %)
                 :aria-autocomplete "list"
                 :auto-correct "off"}]])

(defn- workspace-select
  "Original: $4h."
  [{:keys [selected-workspace-id-]}]
  [select {:value @selected-workspace-id-
           :options (mapv (fn [w] {:value (:workspace-id w) :label (:name w)})
                          (<sub :workspace.state.get/authed-editor-workspaces))
           :on-change #(reset! selected-workspace-id- %)
           :class (css :flex-shrink 0 :max-width "180px" :margin-right "10px")
           :field-class (cx (css :background-color (v :bg-subtle-elevated) :color (v :fg-base-elevated) :height "24px")
                            [(css "&:hover" {:background-color (v :bg-strong-elevated)})])}])

(defn- header
  "Original: d5h."
  [{:keys [hide-workspace-selection?] :as props}]
  [:div {:class (css :background-color (v :bg-input-search-elevated)
                     :box-shadow "inset 0 -1px 0 0 var(--border-input-search-elevated)"
                     :border-top-left-radius "10px" :border-top-right-radius "10px" :display :flex
                     :flex-direction :column :align-items :stretch :position :relative :z-index 2)
         :on-click stop-propagation}
   [:div {:class (css :display :flex :align-items :center)}
    [search-field props]
    (when-not hide-workspace-selection? [workspace-select props])]])

;; ---------------------------------------------------------------------------
;; Picker

(def ^:private viewport-margin
  "The space kept below the picker. Original: yRd's :margin."
  40)

(defn picker
  "Chooses where an item goes; calls (action-f item workspace event) with
  the chosen parent. Original: h5h, inside yRd (fitted to the viewport's
  bottom edge)."
  [{:keys [workspace-id class style] :as props}]
  (r/with-let [selected-workspace-id- (r/atom (or workspace-id
                                                  (:workspace-id @(flow/subscribe :workspace.state.get/default-copy-move-workspace))))
               search-text- (r/atom "")
               id-root (str (gensym "copy-move"))
               el- (atom nil)
               max-height (r/atom nil)
               _ (flow/dispatch :search.state/set-search-text nil)
               _ (flow/dispatch-sync ::cm/reset-selected-item)
               _ (flow/dispatch-sync ::cm/collapse-all)
               focused? (atom false)
               fit! (fn []
                      (when-let [el @el-]
                        ;; The field asks for focus while the picker is still
                        ;; hidden, so it takes it once the picker shows.
                        (when (and @max-height (not @focused?))
                          (reset! focused? true)
                          (some-> (.querySelector el "input") .focus))
                        (let [h (js/Math.round (- js/window.innerHeight (.-top (.getBoundingClientRect el)) viewport-margin))]
                          (when (not= h @max-height) (reset! max-height h)))))]
    (r/after-render fit!)
    (let [workspace (<sub :workspace.state.get/workspace @selected-workspace-id-)
          {:keys [exclude-parent-ids parent-filter library-only? readwrite-only? on-close exclude-private-section?
                  action-f show-on-top]} props
          props (assoc props
                       :id-root id-root
                       :search-text- search-text-
                       :selected-workspace-id- selected-workspace-id-)]
      [controls/popover {:id cm/picker-id
                         :ref #(reset! el- %)
                         :size :medium
                         :class (cx (css :z-index 1 :width "306px" :background-color (v :bg-raised-elevated) :display :flex
                                         :flex-direction :column)
                                    class)
                         :style (merge style
                                       {:padding 0}
                                       (if @max-height
                                         {:visibility :visible :max-height @max-height}
                                         {:visibility :hidden}))}
       [elevated/elevated {} [header props]]
       [:div {:id (str id-root "-results")
              :class (css :position :relative :z-index 1 :overflow-x :hidden :overflow-y :auto :flex-grow 0)}
        [:div {:class (css :padding-bottom "4px")}
         (when (str/blank? @search-text-)
           ^{:key (str (:workspace-id workspace))}
           [tree-with-filters {:exclude-parent-ids (set exclude-parent-ids)
                               ;; Library-only placement (library.model) isn't ported.
                               :parent-filter (if library-only? (constantly false) (or parent-filter (constantly true)))
                               :workspace workspace
                               :no-name? true
                               :readwrite-only? (if (boolean? readwrite-only?) readwrite-only? true)
                               :on-close on-close
                               :exclude-private-section? exclude-private-section?
                               :action action-f
                               :show-on-top show-on-top}])]]])
    (finally (flow/dispatch :search.state/destroy-search))))
