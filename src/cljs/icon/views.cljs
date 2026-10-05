(ns icon.views
  "The icon picker: a search field, the icon decoration (multicolor, fill,
  outline) and the grid of the icon library's sets and icons. Each use has an
  instance id for its state in icon.state and an appearance map overriding
  the defaults. Original: gXd, BWd, iWd, uWd, kWd, $Wd and LWd with the
  appearance defaults PVd (main.js:230364-230840, 455324).
  TODO(port): the selected set (xWd), the sets (LWd) and the icon grid
  (TWd) and keyboard focus (dWd) read the icon index, which isn't loaded
  locally (see icon.state), so they show nothing, as in the original."
  (:require [common.fancy-input :refer [fancy-input]]
            [common.icon :refer [icon]]
            [common.tooltip :refer [tooltip]]
            [icon.state :as state]
            [reagent.core :as r]
            [red.react :as react]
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

(defn- search-field*
  "Original: iWd."
  [{:keys [appearance search-input-ref- instance-id]}]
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
                 :on-key-down (fn [e] (when-not (= "Escape" (.-key e)) (.stopPropagation e)))}]])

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

(defn- header
  "Original: BWd."
  [{:keys [appearance instance-id] :as props}]
  [:div {:class (cx (css :flex-shrink 0 :flex-grow 0 :display :flex :flex-direction :column
                         :background-color (v :bg-input-search-elevated)
                         :box-shadow "inset 0 -1px 0 0 var(--border-input-search-elevated)")
                    (class-of appearance :header-class :header-style))
         :style (get-in-appearance appearance :header-style)}
   ;; (The selected set, xWd, needs the index.)
   [:div {:class (css :flex-shrink 0 :flex-grow 0 :display :flex)}
    [:f> search-field* props]
    (when (get-in-appearance appearance :icon-deco?)
      [deco-selection {:appearance appearance :instance-id instance-id}])]])

(defn- icons
  "The icons, grouped or not, or an empty block without any. Original: $Wd.
  (Without the index there are none.)"
  [_props]
  [:div])

(defn- stop-scroll-events
  "Wheel and touch events stay in the picker (passive listeners). Original:
  the ZP options of gXd."
  [el]
  (when el
    (doseq [t ["wheel" "touchmove" "touchstart"]]
      (.addEventListener el t stop #js {:passive true}))))

(defn picker
  "{:instance-id :appearance :on-cancel :footer}. Original: gXd (in the
  focus container bXd, which returns the focus where it was when closing)."
  [{:keys [on-cancel appearance footer instance-id] :as props}]
  (r/with-let [scroll-top (r/atom 0)
               search-input-ref- (atom nil)
               restore-focus-to (.-activeElement js/document)]
    (let [props (assoc props :search-input-ref- search-input-ref-)]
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
         ;; (The sets, LWd, above or below the icons, need the index.)
         [icons props]]]
       footer])
    (finally
      (when (and restore-focus-to (.-isConnected restore-focus-to)) (.focus restore-focus-to)))))
