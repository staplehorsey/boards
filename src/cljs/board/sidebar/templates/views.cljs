(ns board.sidebar.templates.views
  "The \"Start with a template\" sidebar's header and content: the suggested
  templates as cards (Use adds one to the board, Preview or a click opens it in
  the template browser), the button to browse them all and the setting to
  stop showing it. Original: board.sidebar.templates.views (ZAh, fBh with VHh,
  THh, WHh and XHh for ZMh, in main.js:333762-333880, 499845-499880)."
  (:require [board.sidebar.templates.state :as state]
            [common.button :as button]
            [common.link :refer [link]]
            [file.sidebar.state]
            [file.sidebar.views :as sidebar]
            [items.state.select]
            [folder.views.grid :as grid]
            [items.model :as model]
            [items.url]
            [items.views.meta :as meta]
            [clojure.string :as str]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defmethod sidebar/sidebar-header* ::state/templates [_ _ _]
  [:h2 {:class (css :color (v :fg-base) :font-size "15px" :font-weight 500 :line-height "19px" :padding "0 20px")}
   "Start with a template"])

(defmethod sidebar/on-sidebar-header-close ::state/templates [_ _]
  (flow/dispatch ::state/show-tourtip-if-not-seen)
  (flow/dispatch ::state/track-close))

(def ^:private overlay-button-position
  (css :bottom "1px" :border-bottom-right-radius "3px" :border-bottom-left-radius "3px" :display :flex :align-items :center
       :justify-content :center :left "1px" :padding-bottom "10px" :pointer-events :none :position :absolute
       :width "calc(100% - 2px)"))

(def ^:private overlay-button
  (cx (css :border-radius "3px" :box-shadow "0 3px 25px #0000001f" :cursor :pointer :display :block
           :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 500 :line-height 1
           :line-height "28px" :width "96px" :outline-style :none :text-align :center
           :transition "opacity,transform" :transition-duration ".1s")
      "us-31d0fb16"
      (css :pointer-events :auto)))

(defn- template-card
  "One suggested template. Original: THh over the item card zHh."
  [file-id template]
  (r/with-let [hover? (r/atom false)]
    (let [hover @hover?
          label (model/item-label template)]
      [:li {:class (cx (css :user-select :none :box-shadow (v :shadow-subtle))
                       "us-bb3272d9"
                       (css :border-radius "3px" :display :flex :flex-direction :column :justify-content :stretch
                            :position :relative :margin-bottom "12px"))
            :on-mouse-enter #(reset! hover? true)
            :on-mouse-leave #(reset! hover? false)
            :on-focus #(reset! hover? true)
            :on-blur #(reset! hover? false)}
       [:span {:class (cx overlay-button-position (css :z-index 2)) :style {:aspect-ratio "300 / 157"}}
        [:button {:type :button
                  :class (cx overlay-button
                             (css :background-color (v :bg-button-blue) :color (v :fg-button-on-color))
                             "us-aafc85dd"
                             (css :border-color (v :bg-button-blue) :border-width "2px" :border-style :solid)
                             "us-399dbe41 us-23d15ea3 us-5d2f0bd5"
                             (if hover
                               (css :transform "translateY(-20px)")
                               (css :opacity 0 :transform "translateY(-12px)")))
                  :on-click #(flow/dispatch ::state/import-template file-id template)}
         "Use"]]
       [link {:route (<sub :items.url/labeled-route template)
              :draggable true :data-wc "item-card"
              :class (css :border-color "var(--item-card-border-color,var(--border-base))" :border-width "1px"
                          :border-style :solid :border-radius "3px" :display :flex :flex-direction :column
                          :justify-content :stretch :outline-style :none :overflow :hidden)
              :on-click (fn [^js e]
                          (when (and (zero? (.-button e)) (not (or (.-metaKey e) (.-ctrlKey e) (.-shiftKey e) (.-altKey e))))
                            (.preventDefault e)
                            (flow/dispatch ::state/preview-template file-id template)))}
        [grid/card-label {:text (if (str/blank? label) "untitled" label)
                          :icon [meta/item-icon template]
                          :class (if (str/blank? label) "us-41de6933" "us-68b53c54")}]
        [grid/card-thumbnail
         [:<>
          [grid/item-thumbnail template]
          [:span {:class (cx (if hover
                               (css :display :block :inset 0 :background-color "oklab(100% 0 5.96046e-8/.4)"
                                    :position :absolute :transition-property :opacity :transition-duration ".1s")
                               (css :display :block :inset 0 :background-color "oklab(100% 0 5.96046e-8/.4)" :opacity 0
                                    :position :absolute :transition-property :opacity :transition-duration ".1s"))
                             "us-31d0fb16")}]]]
        [:span {:class overlay-button-position :style {:aspect-ratio "300 / 157"}}
         [:span {:class (cx overlay-button
                            (css :background-color (v :bg-raised) :border-color (v :bg-raised) :border-width "2px"
                                 :border-style :solid :color (v :fg-base))
                            "us-3a287d28"
                            (if hover
                              (css :transform "translateY(20px)")
                              (css :opacity 0 :transform "translateY(28px)")))}
          "Preview"]]]])))

(defn- template-list
  "Original: VHh."
  [file-id]
  (let [templates (<sub ::state/suggested-templates file-id)]
    [:div {:class (cx "us-a1de7c0e" (css :flex-grow 1 :overflow-y :scroll :position :relative))}
     (when-not (<sub ::state/importing-template?)
       (into [:ul {:class (css :list-style-type :none :margin 0 :padding "20px 20px 8px")}]
             (map (fn [template] ^{:key (:item-id template)} [template-card file-id template]))
             templates))]))

(defn- browse-button
  "Original: WHh."
  [file-id]
  [button/styled-button {:variant :primary :tint :blue :size :m :class (css :width "100%" :height "40px")
                         :on-click #(flow/dispatch ::state/browse-all-templates file-id)}
   [button/button-icon :template-20]
   [button/centered "Browse all templates"]])

(defn- always-show-checkbox
  "Original: XHh with the fancy checkbox Jee."
  []
  (let [skip? (<sub ::state/skip?)
        label "Always show for new boards"]
    [:label {:class (cx (css :display :inline-flex :align-items :center :gap "8px") "us-fddbdb99"
                        (css :cursor :pointer :color (v :fg-base) :font-family "Dinsical,system-ui,sans-serif"
                             :font-size "16px" :font-weight 400 :line-height 1))
             :style {:padding-block "16px" :width "100%"}}
     [:span {:class (cx (css :display :block :position :relative :user-select :none
                             :background-color "var(--fancy-checkbox-box-background-color)" "fancy-checkbox-box")
                        ;; The colors of the checkbox: its --fancy-checkbox-… variables.
                        "us-782cc136")
             :content-editable false
             :style {"--fancy-checkbox-box-background-color" "var(--fancy-checkbox-background-color)"
                     :border-radius "2px" :height "16px" :width "16px"}}
      [:div {:role :checkbox :aria-checked (not skip?) :aria-label label :tab-index 0
             :class (cx (css :position :absolute :top 0 :left 0 :z-index 1) "us-f3397aed"
                        (css :border-color "#0000" :border-radius :inherit)
                        "us-ddaf8b98 us-48532285 us-841f5e76 us-5c948fe0"
                        (css :cursor :pointer))
             :style {:border-width "2px" :height "16px" :width "16px"}
             :on-click #(flow/dispatch ::state/set-skip (not skip?))
             :on-key-down (fn [^js e] (when (contains? #{" " "Enter"} (.-key e)) (.preventDefault e) (flow/dispatch ::state/set-skip (not skip?))))}]
      [:svg {:aria-hidden true :width 16 :height 16 :view-box "0 0 16 16"
             :class (css :position :absolute :top 0 :left 0 :pointer-events :none)}
       [:rect {:x 1 :y 1 :width 14 :height 14 :rx 1 :ry 1 :fill :none
               :style {:stroke "var(--fancy-checkbox-active-color)" :transition "stroke 0.3s" :stroke-width 2}}]
       [:rect {:class (css :transform-origin "50%") :x 0 :y 0 :width 16 :height 16 :rx 2 :ry 2
               :style {:fill "var(--fancy-checkbox-active-color)" :transition "opacity 0.15s, transform 0.3s, fill 0.15s"
                       :opacity (if skip? 0 1) :transform (if skip? "scale(.5)" "scale(1)")}}]
       [:g {:class (css :transform-origin "50%" :transition "opacity .15s,transform .3s")
            :style {:opacity (if skip? 0 1) :transform (if skip? "scale(.5)" "scale(1)")}}
        [:svg {:width 16 :height 16 :view-box "0 0 18 18"}
         [:path {:d "M7.05 12.7L4.72 10.63C4.32 10.28 4.27 9.69 4.59 9.28C4.94 8.83 5.6 8.77 6.03 9.15L7.64 10.57L11.86 5.37C12.2 4.95 12.82 4.88 13.25 5.21C13.69 5.55 13.76 6.19 13.41 6.62L8.53 12.63C8.19 13.05 7.58 13.12 7.15 12.79C7.11 12.76 7.08 12.73 7.05 12.7Z"
                 :fill "var(--fancy-checkbox-icon-color)"}]]]]]
     [:span label]]))

(defn- content
  "Original: fBh for the templates sidebar."
  [{:keys [file-id]}]
  (r/with-let [initial-count (do (flow/dispatch ::state/init) (<sub ::state/board-object-count file-id))]
    ;; Putting something on the board puts the sidebar away.
    (when (> (<sub ::state/board-object-count file-id) initial-count)
      (js/setTimeout #(flow/dispatch :file.sidebar.state/close-sidebar) 0))
    [:div {:class (css :display :flex :height "100%" :left 0 :position :absolute :top 0 :width "100%" :flex-direction :column)}
     [template-list file-id]
     [:div {:class (css :flex-shrink 0 :padding "16px 20px 4px" :border-top-color (v :border-subtle) :border-top-width "1px"
                        :border-top-style :solid)}
      [browse-button file-id]
      [always-show-checkbox]]]))

(defmethod sidebar/sidebar-content* ::state/templates [_ _ _]
  (let [file-id (<sub :items.state.select/item-id)]
    [content {:file-id file-id}]))
