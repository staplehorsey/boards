(ns icon.views
  "The icon picker: a search field, the icon decoration (multicolor, fill,
  outline) and the grid of the icon library's sets and icons. Each use has an
  instance id for its state in icon.state and an appearance map overriding
  the defaults. Original: gXd, BWd, iWd, uWd, kWd, $Wd, TWd, SWd, LWd, GWd, xWd and
  dWd (keyboard) with the appearance defaults PVd (main.js:230364-230880, 455324),
  and the icon glyph hXd ($W.hU) the pickers' users show picked icons with."
  (:require [clojure.string :as str]
            [common.elevated :as elevated]
            [common.fancy-input :refer [fancy-input]]
            [common.icon :refer [icon]]
            [common.tooltip :refer [tooltip]]
            [icon.state :as state]
            [reagent.core :as r]
            [red.react :as react]
            [theme.model :as theme]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def default-appearance
  "Original: PVd."
  {:icon-vert-spacing 2
   :group-label-class (cx (css :text-transform :uppercase :letter-spacing ".88px" :font-family "Dinsical,system-ui,sans-serif"
                               :font-size "11px" :font-weight 700 :line-height 1 "us-5f20575c")
                          (css :letter-spacing ".8px"))
   :icon-color "currentColor"
   :icon-size 24
   :icon-horiz-spacing 2
   :set-class (css :padding-block "2px" :padding-inline "4px" :line-height "20px")
   :icon-grid-class (css :background-color (v :bg-menu-elevated) :color (v :fg-base-elevated))
   :icon-deco? false
   :popup-height 286
   :inner-radius 4
   :selected-set-x-class (css :left "-1px" :top "-1px")
   :cols 6
   :focused-set-class (css :background-color (v :border-focus-elevated) :color (v :fg-on-color))
   :search-field-class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400
                                :line-height 1 "us-e5736bec")
                           (css :padding-block "12px" :padding-inline "14px" :height "42px" :line-height "18px"))
   :sets-class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 500 :line-height 1
                        "us-9b995e01")
                   (css :padding-block "6px" :padding-inline "2px"))
   :icon-grid-vert-padding 6
   :icon-padding 6
   :focused-icon-class (css :background-color (v :border-focus-elevated) :color (v :fg-on-color))
   :selected-set-class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 500
                                :line-height 1 "us-9b995e01")
                           (css :background-color (v :bg-accent-purple) :line-height "20px" :padding-block "2px"
                                :padding-inline "4px" :margin-top "8px" :margin-inline "8px"))
   :multicolor-icon-grid-class (css :background-color (v :bg-menu-elevated) :color (v :fg-base-elevated))
   :focused-icon-color "currentColor"
   :icon-grid-horiz-padding 6})

(defn- get-in-appearance
  "Original: WT."
  [appearance k]
  (or (get appearance k) (get default-appearance k)))

(defn- class-of
  "`class-k` of `appearance`, unless it sets `style-k` instead. Original: bWd."
  [appearance class-k style-k]
  (if (contains? appearance style-k) (get appearance class-k) (get-in-appearance appearance class-k)))

(defn- style-of
  "Original: cWd."
  [appearance style-k class-k]
  (if (contains? appearance class-k) (get appearance style-k) (get-in-appearance appearance style-k)))

(defn- stop [^js e] (.stopPropagation e))

(defn- key-is?
  "Original: WK (the key's name, without modifiers)."
  [^js e k]
  (and (= k (.-key e)) (not (.-metaKey e)) (not (.-ctrlKey e)) (not (.-altKey e))))

(defn- search-key-down
  "Enter picks the focused icon or set; the arrows move the focus; backspace on an empty
  field leaves the selected set. Original: dWd."
  [{:keys [on-select appearance instance-id]} ^js e]
  (let [input (.-target e)
        cols (get-in-appearance appearance :cols)
        move! (fn [direction] (flow/dispatch ::state/move-focused-item instance-id direction cols))]
    (when (key-is? e "Enter")
      (when-let [{:keys [type id]} (flow/sub @flow/app-db ::state/focused-item instance-id)]
        (case type
          :icon (on-select (:icon-name id) :color (:icon-color id))
          :set (flow/dispatch ::state/set-selected-set-id instance-id id)
          nil)
        (.preventDefault e)))
    (when (key-is? e "ArrowUp") (move! :up) (.preventDefault e))
    (when (key-is? e "ArrowDown") (move! :down) (.preventDefault e))
    (when (and (key-is? e "ArrowRight")
               (= (.-selectionStart input) (count (.-value input)) (.-selectionEnd input)))
      (move! :right) (.preventDefault e))
    (when (and (key-is? e "ArrowLeft") (not (<sub ::state/first-focused? instance-id)))
      (move! :left) (.preventDefault e))
    (when (and (or (key-is? e "Backspace") (key-is? e "Delete"))
               (zero? (.-selectionStart input)) (zero? (.-selectionEnd input)))
      (flow/dispatch ::state/set-selected-set-id instance-id nil)
      (.preventDefault e))
    (when-not (= "Escape" (.-key e)) (.stopPropagation e))))

(defn- search-field*
  "Original: iWd."
  [{:keys [appearance search-input-ref- instance-id] :as props}]
  (react/use-effect (fn []
                      (let [t (js/setTimeout #(some-> @search-input-ref- .focus) 1)]
                        #(js/clearTimeout t)))
                    #js [])
  [:div {:class (css :flex-grow 1 :min-width 0)}
   [fancy-input {:placeholder "Search icons" :variant :search
                 :ref #(reset! search-input-ref- %)
                 :on-focus #(.select (.-currentTarget %))
                 :value (or (<sub ::state/search-query instance-id) "")
                 :on-mouse-down stop :on-paste stop :on-cut stop :on-copy stop
                 :style (some-> (style-of appearance :search-field-style :search-field-class)
                                (dissoc :background-color :box-shadow))
                 :class (cx (class-of appearance :search-field-class :search-field-style)
                            (css :background-color "#0000" :box-shadow :none))
                 :spell-check false
                 :on-change #(flow/dispatch-sync ::state/search instance-id (.. % -target -value) :quiet)
                 :on-key-down #(search-key-down props %)}]])

(defn- deco-button
  "Original: kWd."
  [{icon-key :icon :keys [active? on-click tooltip-args first? last?]}]
  [tooltip tooltip-args
   [:button {:type :button
             :class (cx (css :flex-shrink 0 :width "24px" :height "24px" :display :flex :align-items :center
                             :justify-content :center "us-661a627a")
                        (when first? (css :border-bottom-left-radius "2px" :border-top-left-radius "2px" "us-c190af7f"))
                        (when last? (css :border-top-right-radius "2px" :border-bottom-right-radius "2px"
                                         "us-99e35c5b us-79d6f957"))
                        (css :cursor :pointer :position :relative)
                        (if active?
                          (css :background-color (v :bg-accent-purple))
                          (cx (css :background-color (v :bg-subtle-elevated))
                              [(css "&:hover" {:background-color (v :bg-menu-item-elevated-hover)})])))
             :aria-description (:tooltip tooltip-args)
             :on-mouse-down #(.preventDefault %)
             :on-click on-click}
    [icon {:icon icon-key :class (if active? (css :color (v :fg-on-color)) (css :color (v :fg-base-elevated)))}]]])

(defn- deco-selection
  "Multicolor, fill and outline. Original: uWd (nWd, pWd, rWd)."
  [{:keys [appearance instance-id]}]
  (let [deco (<sub ::state/icon-deco instance-id)
        set-deco #(flow/dispatch ::state/set-icon-deco instance-id %)]
    [:div {:class (cx (css :flex-shrink 0 :flex-grow 0 :background-color "#0000" :overflow :hidden :margin-top "10px"
                           :margin-right "12px" :margin-bottom "10px" :display :grid
                           :grid-template-columns "repeat(3,1fr)" :column-gap "1px")
                      (class-of appearance :deco-selection-class :deco-selection-style))
           :style (get-in-appearance appearance :deco-selection-style)}
     [deco-button {:on-click #(set-deco :multicolor) :icon :obj-style-multicolor-20 :active? (= :multicolor deco)
                   :first? true :tooltip-args {:tooltip "Multicolor" :alignment :right :distance 68}}]
     [deco-button {:on-click #(set-deco :fill) :icon :obj-square-fill-20 :active? (= :fill deco)
                   :tooltip-args {:tooltip "Fill" :alignment :right :distance 43}}]
     [deco-button {:on-click #(set-deco :outline) :icon :obj-style-transparent-20 :active? (= :outline deco)
                   :last? true :tooltip-args {:tooltip "Outline" :alignment :right :distance 18}}]]))

(defn- selected-set
  "The selected category, with a button to leave it. Original: xWd."
  [{:keys [appearance search-input-ref- instance-id]}]
  (when-let [{:keys [label]} (<sub ::state/selected-set instance-id)]
    [:div {:class (cx (css :color (v :fg-on-color) :font-weight 500 :border-radius "3px" :text-align :center
                           :position :relative)
                      (class-of appearance :selected-set-class :selected-set-style))
           :style (style-of appearance :selected-set-style :selected-set-class)}
     [:div {:class (css :flex-grow 1 :flex-shrink 0 :flex-basis 0 :text-align :center)} label]
     [:button {:type :button
               :class (cx (css :position :absolute) (class-of appearance :selected-set-x-class :selected-set-x-style))
               :style (style-of appearance :selected-set-x-style :selected-set-x-class)
               :aria-label (str "Leave " label " category")
               :on-mouse-down #(.preventDefault %)
               :on-click (fn []
                           (flow/dispatch-sync ::state/set-selected-set-id instance-id nil)
                           (some-> @search-input-ref- .focus))}
      [:svg {:class (cx (css :width "26px" :height "26px") (css :color (v :fg-on-color)))
             :fill "none" :stroke "currentColor" :stroke-width 2}
       [:path {:d "M8,8 L18,18"}]
       [:path {:d "M18,8 L8,18"}]]]]))

(defn- header
  "Original: BWd."
  [{:keys [appearance instance-id] :as props}]
  [:div {:class (cx (css :flex-shrink 0 :flex-grow 0 :display :flex :flex-direction :column
                         :background-color (v :bg-input-search-elevated)
                         :box-shadow "inset 0 -1px 0 0 var(--border-input-search-elevated)")
                    (class-of appearance :header-class :header-style))
         :style (get-in-appearance appearance :header-style)}
   [selected-set props]
   [:div {:class (css :flex-shrink 0 :flex-grow 0 :display :flex)}
    [:f> search-field* props]
    (when (get-in-appearance appearance :icon-deco?)
      [deco-selection {:appearance appearance :instance-id instance-id}])]])

(defn- scroll-into-view!
  "Original: $W.Kr (with the margin of the focused item)."
  [^js el smooth? margin-y]
  (when el
    (set! (.. el -style -scrollMarginBlock) (str margin-y "px"))
    (.scrollIntoView el #js {:block "nearest" :behavior (if smooth? "smooth" "auto")})))

(defn- set-item
  "A category of the list. Original: GWd."
  [{:keys [id label] :as set} {:keys [appearance search-input-ref- instance-id]}]
  (r/with-let [smooth? (atom false)]
    (let [focused? (<sub ::state/focused-set? instance-id set)]
      [:div {:class (cx (css :padding-block "6px" :padding-inline "2px" :margin-block "-4px" :margin-inline "4px")
                        (get-in-appearance appearance :set-wrapper-class))
             :style (get appearance :set-wrapper-style)
             :ref (fn [el]
                    (when (and focused? el) (scroll-into-view! el @smooth? 0))
                    (reset! smooth? true))}
       [:button {:type :button
                 :class (cx (css :border-radius "3px" :cursor :pointer :width "100%" :text-align :left :display :flex
                                 :align-items :center :color (v :fg-base-elevated))
                            [(css "&:hover" {:background-color (v :bg-menu-item-elevated-hover)})
                             (css "&:hover" {:color (v :fg-base-elevated)})]
                            (class-of appearance :set-class :set-style)
                            (when focused? (class-of appearance :focused-set-class :focused-set-style)))
                 :style (merge (style-of appearance :set-style :set-class)
                               (when focused? (style-of appearance :focused-set-style :focused-set-class)))
                 :aria-label label
                 :on-mouse-down (fn [e]
                                  (flow/dispatch-sync ::state/set-selected-set-id instance-id id)
                                  (.preventDefault e))
                 :on-click (fn []
                             (flow/dispatch-sync ::state/set-selected-set-id instance-id id)
                             (some-> @search-input-ref- .focus))}
        label]])))

(defn- sets
  "The categories, above (`top?`) or below the icons. Original: LWd."
  [{:keys [top? appearance instance-id] :as props}]
  (when-let [sets (seq (<sub ::state/filtered-sets instance-id))]
    (let [icons? (boolean (seq (<sub ::state/filtered-icons instance-id)))
          below-icons? (and (not top?) icons?)
          above-icons? (and top? icons?)]
      [:div {:class (cx (css :display :flex :flex-direction :column :font-weight 500)
                        (class-of appearance :sets-class :sets-style))
             :style (merge (style-of appearance :sets-style :sets-class)
                           (cond below-icons? {:padding-top 0} above-icons? {:padding-bottom 0}))
             :role :group :aria-labelledby "icon-categories-label"}
       [:span {:id "icon-categories-label" :class "us-28e93414"} "Choose an icon category"]
       (for [set sets]
         ^{:key (:id set)} [set-item set props])])))

(defn- icon-button
  "An icon of the grid. Original: SWd."
  [{:keys [icon-name icon-color] :as icon-map} {:keys [on-select appearance instance-id]}]
  (r/with-let [smooth? (atom false)
               touch? (atom false)]
    (let [focused? (<sub ::state/focused-icon? instance-id icon-map)
          size (get-in-appearance appearance :icon-size)
          padding (get-in-appearance appearance :icon-padding)
          button-size (+ size (* 2 padding))
          deco (<sub ::state/icon-deco instance-id)
          description (<sub ::state/description icon-name)
          label (or (:tooltip icon-map) description (some-> icon-name (as-> n (if (str/starts-with? n "wx-") (subs n 3) n)) (str/replace "-" " ")))
          color (if icon-color
                  (theme/csscol theme/default-theme icon-color)
                  (get-in-appearance appearance (if focused? :focused-icon-color :icon-color)))]
      [:div {:style (merge {:padding (str (get-in-appearance appearance :icon-vert-spacing) "px "
                                          (get-in-appearance appearance :icon-horiz-spacing) "px")}
                           (get appearance :icon-wrapper-style))
             :ref (fn [el]
                    (when (and focused? el) (scroll-into-view! el @smooth? padding))
                    (reset! smooth? true))}
       [tooltip {:tooltip label :alignment :bottom :distance 6 :delay (when-not description :long)}
        [:button {:type :button
                  :class (cx (css :color :inherit :display :flex :cursor :pointer :border-radius "3px")
                             (if focused? nil (css "&:hover" {:background-color (v :bg-menu-item-elevated-hover)}))
                             (when focused? (class-of appearance :focused-icon-class :focused-icon-style)))
                  :style (merge {:padding padding :width button-size :height button-size}
                                (when focused? (style-of appearance :focused-icon-style :focused-icon-class)))
                  :aria-label (or label icon-name)
                  :data-wc "icon-button"
                  :on-touch-start #(reset! touch? true)
                  :on-mouse-down (fn [e]
                                   (flow/dispatch-sync ::state/set-focused-item instance-id {:type :icon :id icon-map})
                                   (.preventDefault e))
                  :on-click (fn []
                              (flow/dispatch-sync ::state/set-focused-item instance-id {:type :icon :id icon-map})
                              (on-select icon-name :touch? @touch? :color icon-color))}
         (<sub ::state/rendered icon-name
               {:class (cx (css :pointer-events :none)
                           (class-of appearance :icon-graphic-class :icon-graphic-style)
                           (when focused? (class-of appearance :focused-icon-graphic-class :focused-icon-graphic-style)))
                :size size :color color :deco deco
                :style (merge (style-of appearance :icon-graphic-style :icon-graphic-class)
                              (when focused? (style-of appearance :focused-icon-graphic-style :focused-icon-graphic-class)))})]]])))

(defn- icon-row
  "Original: TWd."
  [icons props]
  [:div {:class (cx (css :display :flex) (css :flex-wrap :wrap))}
   (for [{:keys [icon-name icon-color] :as icon-map} icons]
     ^{:key (str icon-name icon-color)} [icon-button icon-map props])])

(defn- icons
  "The icons, grouped or not, or an empty block without any. Original: $Wd. Of the ungrouped ones
  only those up to a screenful below the scroll position are drawn."
  [{:keys [scroll-top- appearance instance-id] :as props}]
  (let [cols (get-in-appearance appearance :cols)
        size (get-in-appearance appearance :icon-size)
        padding (get-in-appearance appearance :icon-padding)
        row-height (+ size (* 2 padding) 2)
        first-index (* (js/Math.floor (/ (max (- @scroll-top- 5) 0) row-height)) cols)
        shown-height (+ size (* 2 padding) (* 2 (get-in-appearance appearance :icon-vert-spacing)))
        last-index (+ first-index (* cols (js/Math.ceil (/ js/window.innerHeight shown-height))))
        grouped? (<sub ::state/group-current-icons? instance-id)
        icons (if grouped? (<sub ::state/filtered-and-grouped-icons instance-id) (take last-index (<sub ::state/filtered-icons instance-id)))]
    (if (seq icons)
      [:div {:class (css :display :flex)
             :style {:padding (str (get-in-appearance appearance :icon-grid-vert-padding) "px "
                                   (get-in-appearance appearance :icon-grid-horiz-padding) "px")}
             :role :group :aria-labelledby "icon-choices-label"}
       [:span {:id "icon-choices-label" :class "us-28e93414"} "Choose an icon"]
       (if grouped?
         (map-indexed
          (fn [i [label group-icons]]
            ^{:key (or label i)}
            [:<>
             [:div {:class (cx (css :font-weight 700 :text-transform :uppercase :color (v :fg-subtle-elevated))
                               (class-of appearance :group-label-class :group-label-style))
                    :style (merge {:margin-top (when-not (zero? i) 8)
                                   :padding (str "4px " (get-in-appearance appearance :icon-grid-horiz-padding) "px")}
                                  (style-of appearance :group-label-style :group-label-class))}
              label]
             [icon-row group-icons props]])
          icons)
         [icon-row icons props])]
      [:div])))

(defn- stop-scroll-events
  "Wheel and touch events stay in the picker (passive listeners). Original:
  the ZP options of gXd."
  [el]
  (when el
    (doseq [t ["wheel" "touchmove" "touchstart"]]
      (.addEventListener el t stop #js {:passive true}))))

(defonce ^{:private true :doc "The search fields of the pickers open, the last opened last."}
  open-pickers (atom []))

(defn picker
  "{:instance-id :appearance :on-cancel :on-select :footer}. `on-select` is called with the
  icon's name and :touch? and :color. Original: gXd (in the focus container bXd, which returns
  the focus where it was when closing, then into the focus container still open under it: the
  board toolbar's picker under the titlebar's has the keys again, and Escape closes it)."
  [{:keys [on-cancel appearance footer instance-id] :as props}]
  (r/with-let [scroll-top (r/atom 0)
               search-input-ref- (atom nil)
               _ (swap! open-pickers conj search-input-ref-)
               restore-focus-to (.-activeElement js/document)]
    (let [props (assoc props :search-input-ref- search-input-ref- :scroll-top- scroll-top)]
      [:div {:ref stop-scroll-events
             :class (css :width "100%" :height "100%" :overflow :hidden :display :flex :flex-direction :column
                         :align-items :stretch)
             :style {:border-radius (get-in-appearance appearance :inner-radius)}
             :role :menu
             :on-click stop
             :on-mouse-down stop
             :on-key-down (fn [e]
                            (when (= "Escape" (.-key e))
                              (on-cancel {:shortcut "esc"})
                              (.stopPropagation e)))}
       [header props]
       [:div {:class (cx (css :scrollbar-width :none :-ms-overflow-style :none "&::-webkit-scrollbar"
                              {:width 0 :display :none} "us-a1de7c0e")
                         (css :flex-grow 1 :overflow-y :scroll :overflow-x :hidden)
                         (get-in-appearance appearance (if (= :multicolor (<sub ::state/icon-deco instance-id))
                                                         :multicolor-icon-grid-class
                                                         :icon-grid-class)))
              :on-scroll #(reset! scroll-top (.. % -target -scrollTop))}
        [:div {:class (css :height :max-content)
               :style {:width (+ (* (get-in-appearance appearance :cols)
                                    (+ (get-in-appearance appearance :icon-size)
                                       (* 2 (get-in-appearance appearance :icon-horiz-spacing))
                                       (* 2 (get-in-appearance appearance :icon-padding))))
                                 (* 2 (get-in-appearance appearance :icon-grid-horiz-padding)))}}
         (when (<sub ::state/sets-first? instance-id) [sets (assoc props :top? true)])
         [icons props]
         (when-not (<sub ::state/sets-first? instance-id) [sets (assoc props :top? false)])]]
       footer])
    (finally
      (swap! open-pickers (fn [v] (filterv #(not (identical? % search-input-ref-)) v)))
      (when (and restore-focus-to (.-isConnected restore-focus-to)) (.focus restore-focus-to))
      (when-let [^js under (some-> (peek @open-pickers) deref)]
        (when (.-isConnected under) (.focus under))))))

;; ---------------------------------------------------------------------------
;; The glyph of a picked icon

(defn- glyph*
  [{:keys [icon-name size color class style elevated?] :or {size 16}}]
  (let [elevated? (if (some? elevated?) elevated? (elevated/elevated?))
        {css-color :color fill :fill}
        (if color (state/color-style color elevated?) {:fill "currentColor"})
        fill (if (and (nil? css-color) (keyword? color)) (theme/csscol theme/default-theme color) fill)]
    (<sub ::state/rendered icon-name {:size size :deco :fill :color fill :class class
                                      :style (cond-> style css-color (assoc :color css-color))})))

(defn glyph
  "The icon `icon-name` as an <svg> (nothing while its partition loads or when there is no
  such icon). {:icon-name :size :color :class :style :elevated?}: `color` is an item palette
  color (a keyword) or a CSS color, drawn in its -elevated variant on an elevated surface
  (the sidebar, menus) unless `elevated?` says otherwise. Original: hXd (its `elevated?`
  defaults to the elevated context, $W.lP)."
  [{:keys [icon-name] :as props}]
  (when icon-name
    [:f> glyph* props]))
