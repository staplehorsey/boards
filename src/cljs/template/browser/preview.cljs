(ns template.browser.preview
  "A template shown in the template browser: its board on a canvas to look around
  in (read-only), its name and what it is, and the button to use it. Original:
  template.browser.views.preview (Zej, Yej for boards, kej the canvas, Sej, Mej,
  Rej).
  What the original also shows of a template that the service gives it: a
  description, tags and similar templates; the user's own templates have a
  description when they were given one, and no tags."
  (:require [board.canvas.views :as canvas]
            [board.viewport.state :as viewport]
            [board.viewport.views :as viewport-views]
            [common.button :as button]
            [common.icon :as icon]
            [common.resize :as resize]
            [common.tooltip :refer [tooltip]]
            [items.model :as model]
            [items.state.tip]
            [red.keyboard.views :as kb]
            [red.react :as react]
            [reagent.core :as r]
            [template.browser.state :as state]
            [template.builtin :as builtin]
            [template.builtin.views :as builtin-views]
            [theme.state.token :as token]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private aspect
  "The canvas is this much wider than high. Original: mej."
  1.8054)

(defn- zoom-buttons
  "Original: the preview's own action bar."
  [vk initial-zoom]
  (let [zoom (<sub ::viewport/zoom vk)
        button (fn [label icon-name left? disabled? on-click]
                 [:button {:type :button :aria-label label :disabled disabled? :on-click on-click
                           :class (cx (css :display :flex :align-items :center :justify-content :center :width "24px" :height "24px"
                                           :flex-shrink 0 :padding 0 :border-radius 0)
                                      (if left?
                                        (css :border-bottom-left-radius "6px" :border-top-left-radius "6px")
                                        (css :border-top-right-radius "6px" :border-bottom-right-radius "6px"))
                                      (css :background-color (v :bg-actionbar) :color (v :fg-base))
                                      (if disabled? "us-ef591e77 us-20b0917b us-c2ed0ac0" "us-90c8a972 us-a1b1d340 us-4cda0f7c"))}
                  [icon/icon {:icon icon-name}]])]
    [:div {:aria-hidden false
           :class (css :user-select :none :position :absolute :right "10px" :bottom "10px" :display :flex :border-radius "6px"
                       :z-index 5 :background-color (v :bg-actionbar) :box-shadow (v :shadow-subtler))}
     [button "Zoom out" :minus-20 true (<= zoom (or @initial-zoom zoom)) #(flow/dispatch ::viewport/zoom-out vk)]
     [button "Zoom in" :plus-20 false false #(flow/dispatch ::viewport/zoom-in vk)]]))

(defn- builtin-picture
  "A built-in template is not a board of the library: its picture stands for the canvas."
  [template size]
  (let [{:keys [height]} size]
    [:div {:class (css :border-top-right-radius "10px" :overflow :hidden :position :relative)
           :style {:height height :max-height "524px" :background-color (token/theme-csscol nil :canvas)}}
     [builtin-views/preview-picture template]]))

(defn- template-canvas
  "The template's board, read-only, to zoom and pan. Original: kej."
  [template size]
  (r/with-let [initial-zoom (r/atom nil)]
    (let [id (:item-id template)
          {:keys [width height]} size
          vk (assoc (viewport/viewport-key id (str "template-preview-" id "-" (js/Math.round height) "-" (js/Math.round width)))
                    :embed? true :margin 160)
          bg (token/theme-csscol id :canvas)]
      [:div {:class (css :border-top-right-radius "10px" :overflow :hidden :position :relative)
             :style {:height height :max-height "524px"}}
       [:div {:class (css :position :absolute :inset 0 :width "100%" :height "100%") :style {:background-color bg}}
        [react/provider {:context viewport-views/viewport-key-context :value vk}
         [:<>
          [canvas/canvas-container vk {:embed? true :on-ready #(when-not @initial-zoom
                                                                  (reset! initial-zoom (flow/sub @flow/app-db ::viewport/zoom vk)))}]
          [zoom-buttons vk initial-zoom]]]]])))

(defn- back []
  [tooltip {:tooltip "Back" :shortcut ["Esc"] :alignment :right}
   [button/styled-button {:variant :borderless :tint :neutral :size :tiny :aria {:label "Back"}
                          :class "us-ba07f631 us-c786a228 us-ee7f8558 us-29a0b051 us-35096c90 us-4f523211 us-7cf65533"
                          :on-click #(flow/dispatch ::state/preview-template nil)}
    [button/button-icon :arrow-left-20]]])

(defn- badge
  "What kind of template it is. Original: Rej."
  [template]
  (let [workspace (<sub ::state/workspace-name)]
    [:span {:class "us-65b66b62 us-41de6933 us-697757cf us-a37c2fbf us-a9d02b25 us-14d2eb58 us-af45ab3d us-55dfc0f6"}
     [icon/icon {:icon :building-16 :class (css :color (v :fg-subtlest) :display :inline-block :margin-right "6px"
                                                :position :relative :top "-2px" :vertical-align :middle)}]
     (if (builtin/builtin? template) "Starter template" (str workspace " template"))]))

(defn- use-buttons
  "Use template, and without the tips the template has. Original: Mej with Jej, Kej, Lej."
  [template]
  (r/with-let [more? (r/atom false)]
    (let [id (:item-id template)
          tips? (if (builtin/builtin? template) (builtin/tips? template) (seq (<sub :items.state.tip/tips id)))]
      [:div {:class (css :margin-bottom "20px" :position :relative)}
       [:div {:class (css :display :flex)}
        [button/styled-button {:variant :primary :tint :blue :size :l :data-wc "use-template"
                               :class (css :flex-grow 1)
                               :on-click #(flow/dispatch ::state/use-template {:template-id id})}
         "Use template"]
        (when tips?
          [button/styled-button {:variant :primary :tint :blue :size :l :aria {:label "Show more options"}
                                 :on-click (fn [^js e] (.stopPropagation e) (swap! more? not))}
           [icon/icon {:icon :chevron-down-12}]])]
       (when (and tips? @more?)
         [button/styled-button {:variant :secondary :size :m :class (css :margin-top "8px" :width "100%")
                                :on-click #(flow/dispatch ::state/use-template {:template-id id :without-tips? true})}
          "Use without tips"])])))

(defn preview
  "Template `template`'s preview. Original: Zej and Yej."
  [template]
  (r/with-let [size (r/atom {:width 0 :height 0})]
    (let [{:keys [width height]} @size
          canvas-height (min (/ width aspect) (- height 124))]
      [resize/observer {:on-resize (fn [entries]
                                     (let [rect (.-contentRect (first entries))]
                                       (reset! size {:width (.-width rect) :height (.-height rect)})))}
       [:div {:class (css :display :flex :flex-grow 1 :position :relative)}
        [kb/bindings {"esc" (fn [] (flow/dispatch ::state/preview-template nil) true)}]
        [back]
        [:div {:class (css :overflow-x :hidden :overflow-y :scroll :position :relative :width "100%" :z-index 1)}
         (when (pos? width)
           (if (builtin/builtin? template)
             [builtin-picture template {:width width :height canvas-height}]
             [template-canvas template {:width width :height canvas-height}]))
         [:div {:class (css :padding "40px")}
          [:div {:class (css :display :flex :margin-bottom "32px")}
           [:div {:class (css :color (v :fg-base) :flex-grow 1)}
            [:h2 {:class "us-5fbd7ade us-a44367ec us-306df279"}
             (model/item-label template)]
            [badge template]
            [:p {:class "us-ebb68fdf us-944c8835"}
             (get-in template [:data :description])]]
           [:div {:class (css :flex-shrink 0 :margin-left "40px" :width "264px")}
            [use-buttons template]]]]]]])))
