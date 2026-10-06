(ns theme.editor.views
  "The \"Edit color theme\" dialog: the board theme's colors as swatches, a
  color popover (saturation and value, hue, hex code and name) beside the one
  being edited, and Cancel and Save changes. Original: the dialog of
  main.js:379100-379300 (Rfj, Zfj ...) and the board actions menu's nhi
  (main.js:350738).
  Save as custom theme keeps the theme in the workspace's library, and the Current theme
  list (Nfj's rows) applies one of the library's themes to the board (see theme.editor.state)."
  (:require [app.root.views :as root-views]
            [board.contextbar.views.color :as color]
            [common.button :as button]
            [common.dialog :refer [dialog]]
            [common.elevated :refer [elevated]]
            [common.fancy-input :refer [fancy-input]]
            [common.menu :refer [menu-item]]
            [common.icon :refer [icon]]
            [common.tooltip :refer [tooltip]]
            [items.views.titlebar.actions-menu :as actions-menu]
            [red.color]
            [reagent.core :as r]
            [theme.editor.state :as state]
            [theme.model :as model]
            [theme.state :as theme-state]
            [uni.flow :as flow :refer [<sub]]))

(defn- text-field [{:keys [value on-change on-key-down]}]
  [fancy-input {:size :s :value value
                :on-key-down (fn [^js e] (when-not (= "Escape" (.-key e)) (.stopPropagation e)))
                :on-copy #(.stopPropagation %) :on-cut #(.stopPropagation %) :on-paste #(.stopPropagation %)
                :on-change on-change}])

(defn- labeled [label field]
  [:div {:style {:display :flex}}
   [:label {:style {:flex "1 0 auto" :width "70px" :height "32px" :margin-right "10px" :text-align :right
                    :font-size "15px" :line-height "32px" :font-weight 400}}
    label]
   [:div {:style {:width "160px"}} field]])

(defn- hex-field
  "Typed text stays until it makes a color, which shows as its hex code."
  [{:keys [hsv on-change]}]
  (let [text (r/atom nil)]
    (fn [{:keys [hsv on-change]}]
      [text-field {:value (or @text (red.color/hsv->hex (nth hsv 0) (nth hsv 1) (nth hsv 2)))
                   :on-change (fn [^js e]
                                (let [v (.. e -target -value)
                                      parsed (red.color/parse-hex v)]
                                  (reset! text (if parsed nil v))
                                  (when parsed (on-change parsed))))}])))

(defn- color-popover
  "Beside swatch `rect`: edits color `k`."
  [{:keys [board-id k rect theme]}]
  (r/with-let [initial @(red.color/->hsva (model/csscol theme k))
               hsv (r/atom (vec (take 3 initial)))]
    (let [set-hsv! (fn [new-hsv] (reset! hsv new-hsv) (flow/dispatch ::state/set-hsv-color board-id k new-hsv))]
      [elevated {}
       [:div {:data-wc "color-theme-editor"
              :on-mouse-down #(.stopPropagation %)
              :style {:position :fixed :z-index 5 :width "280px" :padding "20px" :box-sizing :border-box
                      :left (str (+ (:right rect) 10) "px") :top (str (- (+ (:top rect) (/ (:height rect) 2)) 149) "px")
                      :border-radius "3px" :color "#fff" :font-size "13px" :font-weight 500
                      :background-color "var(--us-bg-raised-elevated-582152db)"}}
        [:div {:style {:position :absolute :left "-4px" :top "145px" :width "8px" :height "8px" :transform "rotate(45deg)"
                       :background-color "var(--us-bg-raised-elevated-582152db)"}}]
        [:div {:style {:margin-bottom "20px"}} [color/saturation-value-area {:hsv @hsv :on-change set-hsv! :height 128}]]
        [:div {:style {:margin-bottom "20px"}} [color/hue-slider {:hsv @hsv :on-change set-hsv!}]]
        [:div {:style {:display :grid :gap "10px"}}
         [labeled "Hex #:" [hex-field {:hsv @hsv :on-change set-hsv!}]]
         [labeled "Name:" [text-field {:value (model/color-name theme k)
                                       :on-change #(flow/dispatch ::state/set-color-name board-id k (.. % -target -value))}]]]]])))

(defn- swatch
  [{:keys [theme k small? on-click]}]
  (let [dark? (model/dark-text? theme k)]
    [:button {:type :button :data-wc "color-theme-swatch" :aria-label (model/color-name theme k)
              :on-click on-click
              :style {:display :flex :align-items :center :justify-content :center :width "100%" :border-style :none
                      :border-radius "3px" :cursor :pointer :height (if small? "37px" "83px")
                      :padding (if small? "0 8px" "0 10px") :font-size (if small? "14px" "18px")
                      :font-family "Dinsical,system-ui,sans-serif" :font-weight 500
                      :color (if dark? "rgb(40, 54, 67)" "#fff")
                      :background-color (model/csscol theme k)
                      :box-shadow "0 1px 2px rgba(15,18,21,.12), 0 1px 3px rgba(15,18,21,.08)"}}
     (model/color-name theme k)]))

(defn- theme-list
  "The Current theme button and its list: the library's custom themes, and the default theme.
  Original: Rfj (the button) with Nfj (a row: the name and the theme's colors)."
  [board-id]
  (r/with-let [open? (r/atom false)]
    (let [themes (<sub ::state/library-themes)
          row (fn [k title colors on-click]
                ^{:key k}
                [:button {:type :button :role :menuitem :on-click (fn [e] (.stopPropagation e) (reset! open? false) (on-click))
                          :style {:display :flex :align-items :center :gap "8px" :width "100%" :padding "8px 12px" :border :none
                                  :background :transparent :cursor :pointer :font "inherit" :text-align :left}}
                 [:span {:style {:display :flex}}
                  (for [[i c] (map-indexed vector colors)]
                    ^{:key i} [:span {:style {:width "12px" :height "12px" :border-radius "50%" :background-color c :margin-left (if (zero? i) 0 -3)
                                              :box-shadow "0 0 0 1px #fff"}}])]
                 [:span {:style {:flex 1}} title]])]
      [:div {:style {:position :relative}}
       [button/styled-button {:size :s :style {:padding "0 12px" :gap "4px"} :data-wc "current-theme" :aria {:haspopup "menu"}
                              :on-click (fn [e] (.stopPropagation e) (swap! open? not))}
        (<sub ::state/current-theme-name board-id)
        [icon {:icon :chevron-down-16}]]
       (when @open?
         [:div {:role :menu :data-wc "theme-list"
                :style {:position :absolute :top "36px" :left 0 :z-index 3 :min-width "240px" :max-height "260px" :overflow :auto
                        :background "#fff" :border-radius "6px" :padding "4px 0"
                        :box-shadow "0 2px 8px rgba(15,18,21,.2)"}}
          (row :default "Default theme" [] #(flow/dispatch ::state/apply-library-theme board-id nil))
          (for [t themes]
            (row (:item-id t) (get-in t [:data :title])
                 (keep #(get-in t [:data :colors % :css-color]) (take 4 model/picker-colors))
                 #(flow/dispatch ::state/apply-library-theme board-id (:item-id t))))])])))

(defn- edit-dialog* [{:keys [board-id]}]
  (r/with-let [editing (r/atom nil)]
    (let [theme (model/resolve-theme (<sub ::theme-state/theme board-id))
          changed? (<sub ::state/changes-made?)
          cancel! #(flow/dispatch ::state/cancel-editing)]
      [dialog {:on-close (fn [_] (if @editing (reset! editing nil) (cancel!)))
               :class "us-theme-edit-scrim"}
       [:div {:role :document :data-wc "edit-color-theme"
              :on-click #(when @editing (reset! editing nil))
              :style {:position :relative :left "-7.5px" :width "697px" :max-width "100%" :margin "auto" :border-radius "6px"
                      :font-size "16px" :line-height "24px" :color "oklch(33% .029558 248)"
                      :background-color "oklch(98% .0025 248)"}}
        [:button {:type :button :aria-label "Close" :on-click (fn [e] (.stopPropagation e) (cancel!))
                  :style {:position :absolute :top "8px" :right "8px" :width "32px" :height "32px" :display :flex
                          :align-items :center :justify-content :center :border-style :none :border-radius "4px"
                          :background-color "#0000" :color "oklch(65% .027493 248)" :cursor :pointer}}
         [icon {:icon :close-16}]]
        [:header [:h1 {:style {:margin 0 :padding "40px 0 24px" :font-size "24px" :font-weight 700 :line-height "28.8px"
                               :text-align :center}}
                  "Edit color theme"]]
        [:div {:style {:padding "0 48px"}}
         [:div {:style {:display :flex :justify-content :space-between :height "32px"}}
          [:div {:style {:display :flex :align-items :center :gap "9px"}}
           [:label {:style {:font-size "15px" :line-height "15px" :font-weight 500}} "Current theme: "]
           [theme-list board-id]]]
         [:div {:style {:padding "16px 0 27px"}}
          [:div {:style {:display :grid :grid-template-columns "repeat(4, 1fr)" :gap "8px" :margin-bottom "8px"}}
           (for [[i k] (map-indexed vector model/picker-colors)]
             ^{:key k}
             [swatch {:theme theme :k k :small? (< i 4)
                      :on-click (fn [^js e]
                                  (.stopPropagation e)
                                  (let [r (.getBoundingClientRect (.-currentTarget e))]
                                    (reset! editing {:k k :rect {:right (.-right r) :top (.-top r) :height (.-height r)}})))}])]]
         [:div {:style {:padding "15px 0 40px" :border-top "1px solid oklch(90% .0107 248)"}}
          [:div {:style {:display :flex :align-items :center :justify-content :space-between :height "40px"}}
           [tooltip {:tooltip "Save this theme to reuse on other boards" :alignment :top :distance 10}
            [button/styled-button {:size :m :data-wc "save-custom-theme" :style {:padding "0 12px" :gap "8px"}
                                   :on-click #(flow/dispatch ::state/save-custom-theme board-id)}
             [icon {:icon :theme-20 :width 16 :height 16}] "Save as custom theme"]]
           [:div {:style {:display :flex :gap "16px" :justify-content :flex-end}}
            [button/styled-button {:size :m :style {:padding "0 20px"} :on-click cancel!} "Cancel"]
            [button/styled-button {:variant :primary :size :m :disabled? (not changed?) :style {:padding "0 20px"}
                                   :on-click #(flow/dispatch ::state/finish-editing)}
             "Save changes"]]]]]
        (when-let [{:keys [k rect]} @editing]
          ^{:key k} [color-popover {:board-id board-id :k k :rect rect :theme theme}])]])))

(defmethod root-views/modal-view* ::state/dialog [_ args] [edit-dialog* args])

;; The board menu's entry. Original: nhi (file-type-menu-content* :board).
(defmethod actions-menu/file-type-menu-content* :board [{:keys [item] :as props}]
  [:<>
   [menu-item {:title "Edit color theme..." :icon :theme-20
               :on-click #(flow/dispatch :theme.editor.state/show-theme-editor (:item-id item))}]
   [actions-menu/hide-cursors-entry props]
   [actions-menu/export-tasks props]])
