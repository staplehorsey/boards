(ns editor.callout.views
  "A callout's button (its icon, at its left corner) and the menu it opens: the
  icon picker with a row of the callout colors under it. Original:
  editor.callout.plugin and editor.callout.state/icon-picker-position."
  (:require ["react-dom" :as react-dom]
            [editor.callout.state :as state]
            [icon.views :as icon-views]
            [page.state :as page]
            [reagent.core :as r]
            [red.keyboard.views :as kb]
            [uni.flow :as flow :refer [<sub]]))

(defn button
  "The button of the callout that block `block-id` of doc `editor-id` starts."
  [editor-id block-id color icon]
  [:button {:type :button :aria-description "Change appearance" :aria-label "Change appearance" :data-wc "callout-button"
            :content-editable false
            :on-mouse-down #(.preventDefault %)
            :on-click (fn [^js e] (.stopPropagation e) (flow/dispatch ::state/open editor-id block-id))
            :style {:position :absolute :left 0 :top 0 :margin "4px" :width "32px" :height "32px" :padding "8px" :border 0
                    :border-radius "4px" :background :none :cursor :pointer :box-sizing :border-box
                    :color (state/foreground color)}}
   [icon-views/glyph {:icon-name icon :size 16}]])

(defn- color-row [vk editor-id block-id current]
  [:div {:style {:display :flex :align-items :center :justify-content :center :gap "9px" :height "43px" :flex-shrink 0
                 :box-shadow "inset 0 1px 0 0 rgba(255,255,255,0.08)"}}
   (for [[c _ _] state/colors]
     ^{:key c}
     [:button {:type :button :aria-label c :aria-pressed (= c current) :data-color c
               :on-click #(flow/dispatch-sync ::state/set-look vk editor-id block-id {:callout-color c})
               :style {:width "20px" :height "20px" :padding 0 :border-radius "50%" :cursor :pointer
                       :border (if (= c current) "2px solid white" "2px solid transparent")
                       :background (state/foreground c) :box-sizing :border-box}}])])

(defn- popup [vk editor-id block-id]
  (let [el (js/document.querySelector (str "[data-callout-id=\"" block-id "\"]"))
        r (some-> el .getBoundingClientRect)
        o (<sub ::page/doc editor-id)
        block (get-in o [:data :content block-id])
        color (:callout-color block state/default-color)]
    (when r
      [:<>
       [kb/bindings {"esc" (fn [] (flow/dispatch ::state/close) true)} :modal? true]
       [:div {:data-wc "callout-menu-backdrop" :on-mouse-down #(flow/dispatch ::state/close)
              :style {:position :fixed :inset 0 :z-index 499}}]
       [:div {:data-wc "callout-menu" :on-mouse-down #(.stopPropagation %)
              :style {:position :fixed :left (+ (.-x r) 4) :top (- (.-bottom r) 3) :z-index 500 :width "366px" :height "353px"
                      :display :flex :flex-direction :column :overflow :hidden :border-radius "8px"
                      :background "oklch(0.33 0.029558 248)" :box-shadow "0 8px 24px rgba(0,0,0,0.3)" :color "white"}}
        [:div {:style {:flex 1 :min-height 0}}
         [icon-views/picker {:instance-id :icon-picker/callout
                             :appearance {:cols 8 :icon-deco? false}
                             :on-select (fn [icon-name & _]
                                          (flow/dispatch-sync ::state/set-look vk editor-id block-id {:callout-icon icon-name})
                                          (flow/dispatch ::state/close))
                             :on-cancel #(flow/dispatch ::state/close)}]]
        [color-row vk editor-id block-id color]]])))

(defn menu
  "The open callout menu, if any, in a layer over the page."
  [vk]
  (when-let [{:keys [editor-id block-id]} (<sub ::state/open)]
    (react-dom/createPortal (r/as-element [popup vk editor-id block-id]) js/document.body)))
