(ns items.new.modal.views
  "The create-new modal: a list of the kinds of item to create, each with a
  key to press, and the place they are created in. Original:
  items.new.modal.views (azi and its parts, main.js:360034-360350)."
  (:require [app.root.views :as root-views]
            [common.button :as button]
            [common.dialog :refer [dialog]]
            [common.masked-text :refer [masked-text]]
            [common.icon :refer [icon]]
            [common.shortcut :refer [shortcut]]
            [common.tooltip :refer [tooltip]]
            [items.model :as model]
            [items.new.modal.state :as modal]
            [items.views.copy-move :as copy-move]
            [items.views.meta :as meta]
            [reagent.core :as r]
            [red.keyboard.views :as kb]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- title
  "The part of the heading naming what is created. Original: Gyi."
  []
  (let [t (<sub ::modal/title)]
    (str "Create " (if (or (nil? t) (= "" t)) "new" t))))

(defn- shortcut-chip
  "Original: Jyi."
  [k]
  [:span {:class (css :display :grid :flex-shrink 0 :margin-left :auto :padding-left "16px"
                      :grid-template-areas "\"create-new-shortcut\"")}
   [shortcut k :class (css :justify-self :end :grid-area "create-new-shortcut" "us-3cab86ec")
    :light? true :inner-class (cx (css :height "16px" "us-c72b2fa2") (css :min-width "16px"))]])

(defn- option
  "One kind of item. Original: Tyi."
  [{:keys [idx option]}]
  (let [el (react/use-ref nil)
        selected? (<sub ::modal/selected-option-idx? idx)
        trigger! #(flow/dispatch ::modal/trigger-option (:event option))]
    (react/use-effect (fn []
                        (when (and selected? (.-current el))
                          (.focus (.-current el) #js {:preventScroll true}))
                        js/undefined)
                      #js [selected?])
    [:li
     [:button {:type :button
               :aria-current (when selected? true)
               :data-wc (str "create-new-option-" (name (:kind option)))
               :on-click trigger!
               :on-focus #(flow/dispatch ::modal/set-selected-option-idx idx)
               :on-key-down (fn [^js e]
                              (when (#{"Enter" " "} (.-key e))
                                (.preventDefault e)
                                (.stopPropagation e)
                                (trigger!)))
               :ref (fn [node] (set! (.-current el) node))
               :class (cx (css :display :flex :align-items :center :width "100%" :height "32px" :padding-inline "8px"
                               :border-radius "6px" :color (v :fg-base))
                          [(css "&:hover" {:background-color (v :bg-menu-item-hover)})]
                          [(css "&:focus-visible" {:outline-style :none})]
                          (when selected?
                            [(css :background-color (v :bg-menu-item-selected))
                             (css "&:hover" {:background-color (v :bg-menu-item-selected)})]))}
      [icon {:icon (:icon option) :width 20 :height 20 :color (or (:color option) "var(--us-fg-icon-gray-d02435a8)")}]
      [:span {:class (cx (css :margin-left "8px" :min-width 0 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap)
                         "us-86e79ae0")}
       (:title option)]
      [shortcut-chip (:shortcut option)]]]))

(defn- separator
  "Original: Uyi."
  []
  [:li {:role :separator :class (css :margin-block "2px" :border-top-color (v :border-subtle) :border-top-width "1px"
                                     :border-top-style :solid)}])

(defn- options
  "Original: Vyi."
  []
  [:div {:class (css :min-height 0 :overflow-x :hidden :overflow-y :auto :padding-top "6px" :padding-left "32px"
                     :padding-bottom "32px")}
   [:ol {:class (css :list-style-type :none :margin 0 :padding 0 :display :flex :flex-direction :column :width "416px"
                     :gap "4px")}
    (for [[idx opt] (map-indexed vector (<sub ::modal/options))]
      ^{:key (:kind opt)}
      [:<>
       (when (:separator? opt) [separator])
       [:f> option {:idx idx :option opt}]])]])

(defn- heading
  "Original: Qyi."
  [id]
  [:h1 {:id id
        :class (cx (css :margin-inline "32px" :margin-top "32px" :margin-bottom 0 :padding-bottom "8px" :padding-inline "8px"
                        :color (v :fg-subtler) :border-bottom-color (v :border-subtle) :border-bottom-width "1px"
                        :border-bottom-style :solid)
                   "us-fd82f048")}
   (title)])

(defn- location-button
  "Shows where the new item goes, and chooses another place. Original: Pyi
  and Kyi."
  [open-]
  (let [location (<sub ::modal/location)]
    [tooltip {:tooltip "Location" :shortcut "l" :alignment :bottom :distance 8}
     [:button {:type :button
               :data-wc "create-new-location"
               :aria-label "Select location"
               :on-click #(swap! open- not)
               :class (css :max-width "424px" :display :flex :align-items :center :height "32px" :padding-inline "8px"
                           :border-radius "6px"
                           "&:hover" {:background-color (v :bg-menu-item-hover)}
                           "&:focus-visible" {:outline-style :none})}
      [:span {:class (cx (css :flex-grow 1 :flex-shrink 1 :display :flex :align-items :center :height "100%" :min-width 0
                              :overflow :hidden)
                         "us-86e79ae0")}
       [meta/item-icon location {:class (css :margin-right "8px")}]
       [masked-text {:mask-left 2 :mask-right 8 :class (css :min-width 0)} (model/item-label location)]]]]))

(defn- location-picker
  "Chooses another place for the new item. Original: Myi."
  [open-]
  [copy-move/picker {:title "Select or search location"
                     :hide-workspace-selection? true
                     :style {:position :absolute :top "45px" :left "8px" :width "464px"}
                     :action-f (fn [target]
                                 (flow/dispatch ::modal/set-location-id (:item-id target))
                                 (reset! open- false))
                     :on-close #(reset! open- false)}])

(defn- close-button
  "Original: FT."
  []
  [button/styled-button {:variant :borderless :size :tiny :aria {:label "Close"}
                         :on-click #(flow/dispatch ::modal/teardown)
                         :class (cx (css :height "32px" :padding 0 :position :absolute :right "8px" :top "8px"
                                         :width "32px" :z-index 1)
                                    (css :color (v :fg-subtler))
                                    [(css "&:not(:disabled):hover" {:color (v :fg-base)})])}
   [button/button-icon :close-16]])

(defn- announcement
  "What pressing enter does, read out as it changes. Original: Yyi."
  []
  (let [idx (<sub ::modal/selected-option-idx)
        text (if (= -1 idx)
               "Hit enter to select location"
               (some->> (<sub ::modal/selected-option) :title (str "Hit enter to create ")))]
    (when text
      ^{:key text}
      [:span {:aria-live "polite" :class "us-28e93414"} text])))

(defn- key-bindings
  "Up and down, enter and the option letters. Original: Xyi."
  [location-el]
  (let [options (<sub ::modal/options)
        at-location? (<sub ::modal/selected-option-idx? -1)]
    [kb/bindings (into {"up" #(do (flow/dispatch ::modal/select-adjacent-option -1) true)
                        "down" #(do (flow/dispatch ::modal/select-adjacent-option 1) true)
                        "enter" #(do (if at-location?
                                       (some-> @location-el .click)
                                       (flow/dispatch ::modal/trigger-selected-option))
                                     true)
                        "esc" #(do (flow/dispatch ::modal/teardown) true)}
                       (for [{:keys [shortcut event]} options]
                         [shortcut #(do (flow/dispatch ::modal/trigger-option event) true)]))
     :modal? true]))

(defn- create-new
  "Original: azi."
  []
  (r/with-let [heading-id (str "create-new-heading" (gensym ""))
               picker-open- (r/atom false)
               location-el (atom nil)]
    [dialog {:aria-labelledby heading-id :on-close #(flow/dispatch ::modal/teardown)}
     [announcement]
     ;; The picker's search field takes the letters, so the keys wait.
     (when-not @picker-open- [key-bindings location-el])
     [:section {:data-wc "create-new-modal"
                :ref (fn [el] (reset! location-el (some-> el (.querySelector "[data-wc=create-new-location]"))))
                :class (css :user-select :none :background-color (v :bg-modal) :border-radius "10px"
                            :box-shadow (v :shadow-strongest-elevated) :color (v :fg-base) :display :flex
                            :flex-direction :column :min-height "348px" :max-height "100%" :max-width "480px"
                            :overflow :hidden :position :relative :width "100%")}
      [:div {:class (css :width "480px" :padding "8px" :border-bottom-color (v :border-subtle)
                         :border-bottom-width "1px" :border-bottom-style :solid)}
       [location-button picker-open-]
       [close-button]]
      [heading heading-id]
      [options]
      (when @picker-open- [location-picker picker-open-])]]))

(defmethod root-views/modal-view* modal/modal-id [_ & _] [create-new])
