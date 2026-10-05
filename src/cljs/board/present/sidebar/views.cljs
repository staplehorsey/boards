(ns board.present.sidebar.views
  "The present panel: its header (Add section, Present) and the list of the
  board's views, which navigates to a view, renames, skips or deletes it, and
  reorders by dragging. Original: Tci, kdi and their parts (main.js:347414-347710)."
  (:require [account.userevent.state]
            [board.contextbar.views.controls :as controls]
            [board.frame.section.state]
            [board.frame.state]
            [board.present.primary.state :as primary]
            [board.present.sidebar.state :as state]
            [board.present.state :as present]
            [board.selection.state]
            [board.viewport.main.state :as main]
            [clojure.string :as str]
            [color-mode.state]
            [common.button :as button]
            [common.elevated :refer [elevated]]
            [common.fancy-input :refer [fancy-input]]
            [common.hover :refer [hoverable]]
            [common.icon :refer [icon]]
            [common.link :refer [link]]
            [common.masked-text :refer [masked-text]]
            [common.menu :as menu]
            [file.sidebar.views :as sidebar]
            [reagent.core :as r]
            [red.dom :as dom]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

;; ---------------------------------------------------------------------------
;; Header

(defn- header-button
  "Original: Pci (HY)."
  [{:keys [text on-click disabled?] icon-name :icon}]
  [button/styled-button {:variant :secondary :size :xxs :on-click on-click :disabled? disabled? :class (css :height "28px")}
   [button/button-icon icon-name {:color "var(--us-fg-accent-purple-4f1c4388)"}]
   [button/centered text]])

(defn- header
  "Original: Tci (Oci, Qci, Sci)."
  []
  (let [vk (<sub ::main/selected-file-viewport-key)]
    [:div {:class (css :user-select :none :display :flex :align-items :center :gap "10px")}
     [:div {:class (css :font-size "17px" :line-height "19px" :font-weight 500 :color (v :fg-base) :padding-left "20px"
                        :padding-right "7px")}
      "Present"]
     [header-button {:text "Add section" :icon :add-20
                     :on-click #(flow/dispatch :board.frame.section.state/select-section-tool)}]
     [header-button {:text "Present" :icon :actionbar-play-20
                     :disabled? (not (<sub ::present/can-present? vk))
                     :on-click (fn []
                                 (flow/dispatch :account.userevent.state/track :button-click
                                                {:name :present :context :present-sidebar
                                                 :slide-count (flow/sub @flow/app-db ::present/slide-count vk)})
                                 (flow/dispatch-sync ::primary/start-presenting))}]]))

;; ---------------------------------------------------------------------------
;; Rows

(defn- highlight*
  "Highlights the view on the board while mounted. Original: Wci."
  [id]
  (react/use-effect (fn []
                      (flow/dispatch ::primary/update-highlighted-view-ids conj id)
                      #(flow/dispatch ::primary/update-highlighted-view-ids disj id))
                    #js [id])
  nil)

(defn- rename-form
  "Original: bdi."
  [{:keys [view-id title]}]
  (let [done #(flow/dispatch ::state/set-renaming-view-id nil)
        stop #(.stopPropagation %)]
    [:form {:on-submit (fn [e] (done) (.stopPropagation e) (.preventDefault e))
            :class (css :margin-left "2px" :margin-right "-6px")}
     [fancy-input {:placeholder "untitled"
                   :on-focus #(.select (.-target %))
                   :value title
                   :on-blur done
                   :on-paste stop :on-cut stop :on-copy stop
                   :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 500
                                   :line-height 1 "us-4dbaa50b")
                              (css :width "100%"))
                   :auto-focus true
                   :on-change #(flow/dispatch-sync ::state/rename-view view-id (.. % -target -value))
                   :on-key-down (fn [e] (.stopPropagation e) (when (dom/escape-key? e) (done)))}]]))

(defn- row-menu
  "Original: adi."
  [{:keys [view-id skip? hover?- open?-]}]
  [hoverable {:hover- hover?-}
   [:button {:type :button
             :class (cx (css :position :relative)
                        (if @open?- (css :color (v :fg-accent-purple)) (css :color (v :fg-subtler)))
                        [(css "&:hover" {:color (v :fg-accent-purple)})])
             :on-click #(.stopPropagation %)
             :on-mouse-down #(.stopPropagation %)
             :draggable true
             :on-drag-start (fn [e] (.stopPropagation e) (.preventDefault e))}
    [icon {:icon :ellipsis-20 :color :currentColor
           :on-click #(controls/toggle-on-click % open?- :hide-on-escape? true)}]
    [elevated {}
     [controls/popover {:visible? @open?- :arrow-pos [:top -9] :size :medium
                        :class (css :bottom "-10px" :right "-10px" :transform "translateY(100%)" :z-index 1 "us-a0ffe3d9")}
      [menu/menu-item {:title "Rename" :icon :rename-20
                       :on-click #(flow/dispatch ::state/set-renaming-view-id view-id)}]
      [menu/menu-item {:title (if skip? "Show" "Skip") :icon (if skip? :present-slide-show-20 :present-slide-skip-20)
                       :on-click #(flow/dispatch ::state/set-skip-view view-id (not skip?))}]
      [menu/menu-item {:title "Delete" :icon :delete-outline-20 :danger? true
                       :on-click #(flow/dispatch ::state/delete-view view-id)}]]]]])

(defn- row
  "Original: fdi."
  [{:keys [view-id title skip?] icon-name :icon :as v}]
  (r/with-let [el (atom nil)
               pointer-over? (r/atom false)
               hover?- (r/atom false)
               open?- (r/atom false)]
    (let [vk (<sub ::main/selected-file-viewport-key)
          renaming? (<sub ::state/renaming-id? view-id)
          dragged? (<sub ::state/dragged-id? view-id)
          selected? (<sub :board.selection.state/selected-object-id? vk view-id)
          outlined? (<sub :board.frame.state/frame-hover-outline-visible? vk view-id :selected-ok? true)]
      (when (and selected? @el) (.scrollIntoView @el #js {:block "nearest"}))
      [:div {:role :button
             :on-pointer-leave #(reset! pointer-over? false)
             :ref #(reset! el %)
             :on-pointer-enter #(reset! pointer-over? true)
             :on-mouse-down #(reset! open?- false)
             :on-click (when-not renaming? #(flow/dispatch ::present/navigate-to vk view-id))
             :on-drag-start #(flow/dispatch ::state/start-dragging view-id)
             :draggable (not renaming?)
             :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 500 :line-height 1
                             "us-4dbaa50b")
                        (css :display :flex :align-items :center :width "100%" :gap "8px" :height "52px"
                             :padding-inline "16px" :color (v :fg-base))
                        (if dragged? (css :cursor :grabbing) (css :cursor :pointer))
                        (if outlined?
                          (css :border-color (v :fg-accent-purple) :border-width "1px" :border-style :solid)
                          (css :border-color (v :border-subtle) :border-width "1px" :border-style :solid))
                        (css :border-radius "3px" :box-shadow (v :shadow-subtlest))
                        [(css "&:hover" {:border-color (v :border-base) :border-width "1px" :border-style :solid})
                         (css "&:hover" {:box-shadow (v :shadow-subtler)})]
                        (when dragged? (css :opacity ".35"))
                        (when selected? (css :background-color (v :bg-theme-gray-subtlest))))
             :on-drag-end #(flow/dispatch ::state/end-dragging)}
       (when (and @pointer-over? (not @hover?-) (not @open?-) (not renaming?)) [:f> highlight* view-id])
       [icon {:icon icon-name :class (css :flex-shrink 0)}]
       [:div {:class (css :flex-grow 1 :min-width 0 :display :flex :justify-content :flex-start)}
        (if renaming?
          [rename-form v]
          (let [blank? (str/blank? title)]
            [masked-text {:mask-left 8 :mask-right 8
                          :class (cx (css :padding-inline "8px") (when (or skip? blank?) (css :color (v :fg-subtler))))}
             (if blank? "untitled" title)]))]
       (when-not renaming? [row-menu {:view-id view-id :skip? skip? :hover?- hover?- :open?- open?-}])])))

(defn- drop-line
  "Original: gdi."
  [view-id]
  (when (<sub ::state/drop-target? view-id)
    (let [before? (<sub ::state/drop-before-target?)]
      [:div {:class (cx (css :height "2px" :border-radius "1px" :background-color (v :border-accent-blue)
                             :pointer-events :none :position :absolute :left "20px" :right "20px")
                        (if before? (css :top 0) (css :bottom 0))
                        (if before? (css :transform "translateY(-50%)") (css :transform "translateY(50%)")))}])))

(defn- on-drag-over [^js e target-id before?]
  (.stopPropagation e)
  (.preventDefault e)
  (set! (.. e -dataTransfer -dropEffect) "move")
  (flow/dispatch ::state/set-drop-target target-id before? :quiet))

(defn- list-item
  "Original: idi."
  [{:keys [view-id] :as v}]
  (r/with-let [el (atom nil)]
    [:div {:class (css :position :relative :padding-block "4px" :padding-inline "20px")
           :ref #(reset! el %)
           :on-drag-over (fn [^js e]
                           (when (and (flow/sub @flow/app-db ::state/dragging?)
                                      (not (flow/sub @flow/app-db ::state/dragged-id? view-id)))
                             (let [{:keys [y height]} (dom/bounding-rect @el)]
                               (on-drag-over e view-id (< (.-clientY e) (+ y (/ height 2)))))))}
     [row v]
     [drop-line view-id]]))

(defn- end-zone
  "Drops before the first or after the last view. Original: jdi."
  [{:keys [before? flex-grow]}]
  [:div {:class (css :width "100%" :flex-shrink 0 :flex-basis "16px")
         :style {:flex-grow flex-grow}
         :on-drag-over (fn [e] (when (flow/sub @flow/app-db ::state/dragging?) (on-drag-over e nil before?)))}])

(defn- empty-state
  "Original: Vci."
  []
  [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400 :line-height 1.4
                         "us-70ae1703")
                    (css :color (v :fg-subtle) :display :flex :flex-direction :column :height "100%"
                         :justify-content :center :align-items :center :padding "20px" :text-align :center
                         :white-space :pre-line))}
   [:img {:src (if (<sub :color-mode.state/dark-mode?)
                 "/s/images/placeholder-present-floatyframes-dark_aaf9acb984c55664030f812bc05a1d2a.png"
                 "/s/images/placeholder-present-floatyframes_606b457aa49640d5089334777c4bb50f.png")
          :class (css :width "100%" :max-width "150px" :margin-bottom "16px")}]
   "Create a presentation by adding sections\n"
   "and wireframe frames to your board.\n"
   [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "12px" :font-weight 400 :line-height 1.4
                          "us-b6b21f3f")
                     (css :color (v :fg-subtler) :margin-top "8px"))}
    "Learn more about "
    [link {:href "https://legacy.invalid/learn/boards/sections" :target "_blank"
           :class (css :text-decoration-line :underline :color (v :fg-accent-blue))}
     "presenting in Boards"]
    "."]])

(defn- flip-list*
  "Animates its keyed children to their new places when they move.
  Original: nBh (oBh) along :y."
  [duration children]
  (let [els (react/use-ref nil)
        rects (react/use-ref nil)
        _ (when-not (.-current els) (set! (.-current els) (js/Map.)))]
    (react/use-layout-effect
     (fn []
       (let [^js m (.-current els)
             before (or (.-current rects) {})
             after (into {} (for [k (es6-iterator-seq (.keys m))] [k (dom/bounding-rect (.get m k))]))]
         (doseq [[k r] after
                 :let [old (get before k)
                       dy (when old (- (:y old) (:y r)))]
                 :when (and dy (not (zero? dy)))]
           (.animate (.get m k) (clj->js [{:transform (str "translate(0px, " dy "px)")} {:transform "none"}])
                     #js {:duration duration :easing "ease-in-out"}))
         (set! (.-current rects) after))
       nil)
     #js [(pr-str (map #(:key (meta %)) children))])
    (into [:div {:class (css :position :relative)}]
          (for [child children
                :let [k (:key (meta child))]]
            (with-meta (update child 1 assoc :ref (fn [el]
                                                    (if el
                                                      (.set ^js (.-current els) k el)
                                                      (.delete ^js (.-current els) k))))
              (meta child))))))

(defn- content
  "Original: kdi."
  []
  (if-let [views (not-empty (<sub ::state/views-for-sidebar))]
    [:div {:class (css :height "100%" :display :flex :flex-direction :column :overflow-y :auto)}
     [end-zone {:before? true :flex-grow 0}]
     [:f> flip-list* 100 (for [v views] ^{:key (:view-id v)} [:div {} [list-item v]])]
     [end-zone {:before? false :flex-grow 1}]]
    [empty-state]))

(defmethod sidebar/sidebar-header* ::primary/outline [_ _ _] [header])
(defmethod sidebar/sidebar-content* ::primary/outline [_ _ _] [content])
