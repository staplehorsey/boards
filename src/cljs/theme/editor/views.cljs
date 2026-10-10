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
            [board.contextbar.views.controls :as controls]
            [clojure.string :as str]
            [common.button :as button]
            [common.elevated :refer [elevated]]
            [common.fancy-input :refer [fancy-input]]
            [common.menu :refer [menu-item]]
            [common.icon :refer [icon]]
            [common.tooltip :refer [tooltip]]
            [items.views.titlebar.actions-menu :as actions-menu]
            [red.color]
            [reagent.core :as r]
            [settings.layout :as l]
            [theme.editor.state :as state]
            [theme.model :as model]
            [theme.state :as theme-state]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- text-field [{:keys [value on-change on-key-down]}]
  [fancy-input {:size :s :value value
                :on-key-down (fn [^js e] (when-not (= "Escape" (.-key e)) (.stopPropagation e)))
                :on-copy #(.stopPropagation %) :on-cut #(.stopPropagation %) :on-paste #(.stopPropagation %)
                :on-change on-change}])

(defn- labeled
  "A field of the color popover, its label right-aligned before it. Original: wfj's rows."
  [label field]
  [:div {:class (css :display :flex)}
   [:label {:class (css :flex-shrink 0 :width "70px" :height "32px" :margin-right "10px" :text-align :right
                        :font-size "15px" :line-height "32px" :font-weight 400)}
    label]
   [:div {:class (css :width "160px")} field]])

(defn- hex-field
  "Typed text stays until it makes a color, which shows as its hex code."
  [{:keys [hsv on-change]}]
  (let [text (r/atom nil)]
    (fn [{:keys [hsv on-change]}]
      ;; The code without its #, which the label has.
      [text-field {:value (or @text (str/replace (red.color/hsv->hex (nth hsv 0) (nth hsv 1) (nth hsv 2)) #"^#" ""))
                   :on-change (fn [^js e]
                                (let [v (.. e -target -value)
                                      parsed (red.color/parse-hex v)]
                                  (reset! text (if parsed nil v))
                                  (when parsed (on-change parsed))))}])))

(def ^:private popover-class
  "The color popover's box: an elevated menu's background, 3px corners, 13px
  medium text, a grid 10px apart. Original: vfj."
  "us-6dcb5fee us-65cc9983 us-bf33847e us-626df9fb us-3cab86ec us-4976c5c0 us-c90fa100 us-35ccf082 us-0c22c8ff")

(defn- color-popover
  "Beside swatch `rect`: edits color `k`. Original: xfj (wfj's fields under
  the saturation and hue pickers, with Grd's arrow)."
  [{:keys [board-id k rect theme]}]
  (r/with-let [initial @(red.color/->hsva (model/csscol theme k))
               hsv (r/atom (vec (take 3 initial)))]
    (let [set-hsv! (fn [new-hsv] (reset! hsv new-hsv) (flow/dispatch ::state/set-hsv-color board-id k new-hsv))]
      [elevated {}
       [:div {:data-wc "color-theme-editor"
              :on-mouse-down #(.stopPropagation %)
              :class (cx popover-class (css :position :fixed :z-index 5 :width "280px" :padding "20px" :box-sizing :border-box))
              ;; Beside the swatch being edited.
              :style {:left (str (+ (:right rect) 10) "px") :top (str (- (+ (:top rect) (/ (:height rect) 2)) 149) "px")}}
        [:div {:class (css :position :absolute :left "-4px" :top "50%" :margin-top "-4px" :width "8px" :height "8px" :transform "rotate(45deg)"
                           :background-color (v :bg-menu-elevated))}]
        [color/saturation-value-area {:hsv @hsv :on-change set-hsv! :height 128}]
        [color/hue-slider {:hsv @hsv :on-change set-hsv!}]
        [labeled "Hex #:" [hex-field {:hsv @hsv :on-change set-hsv!}]]
        [labeled "Name:" [text-field {:value (model/color-name theme k)
                                      :on-change #(flow/dispatch ::state/set-color-name board-id k (.. % -target -value))}]]]])))

(defn- swatch
  "A color of the theme, its name on it. Original: Bfj over XBi (the first
  four small and locked, the rest large)."
  [{:keys [theme k small? on-click]}]
  (let [dark? (model/dark-text? theme k)]
    [:button {:type :button :data-wc "color-theme-swatch" :aria-label (model/color-name theme k)
              :on-click on-click
              :class (cx (if small? "us-e5736bec" "us-b8feaae0")
                         "us-18c54492 us-0874e10e us-65cc9983 us-095ad1d2 us-53606eab us-56b39a98 us-f845cad6 us-14d2eb58 us-4286499f"
                         (if small? "us-815fce5a us-bcc49d81 us-7fec18f9 us-ed8da762" "us-44f3d7d3 us-2966d13d us-d49f3253 us-5e1c9875")
                         (css :cursor :pointer))
              ;; The color itself, and the text color that reads on it.
              :style {:background-color (model/csscol theme k) :color (if dark? "rgb(40, 54, 67)" "#fff")}}
     [:span {:class "us-697757cf us-dae0b73e us-7abbff65 us-bc32e561"} (model/color-name theme k)]]))

(defn- theme-row
  "A theme in the list: its colors and name. Original: Nfj (a menu row, $W.mQ)."
  [title colors on-click]
  [menu-item {:container* :button :container-props {:type :button}
              :on-click (fn [e] (.stopPropagation e) (on-click))}
   [:span {:class (css :display :flex :align-items :center)}
    (for [[i c] (map-indexed vector colors)]
      ^{:key i} [:span {:class (cx (css :width "12px" :height "12px" :border-radius "50%" :box-shadow "0 0 0 1px #ffffffbf")
                                   (when (pos? i) (css :margin-left "-4px")))
                        ;; The theme's own colors.
                        :style {:background-color c}}])]
   [:span {:class (css :display :block :flex-grow 1 :margin-left "8px" :min-width 0 :overflow :hidden :text-overflow :ellipsis)} title]])

(defn- theme-list
  "The Current theme button and its list: the library's custom themes, and the default theme.
  Original: Rfj (the button) with Pfj (the list, $W.AQ) and Nfj (a row)."
  [board-id]
  (r/with-let [open? (r/atom false)]
    (let [themes (<sub ::state/library-themes)
          pick (fn [f] (fn [] (reset! open? false) (f)))]
      [:div {:class (css :align-items :center :display :flex :width "100%" :gap "9px")}
       [:label {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400 :line-height 1 "us-65b66b62")
                           (css :color (v :fg-base)))}
        "Current theme: "]
       [:div {:class (css :position :relative)}
        [button/styled-button {:size :s :variant :secondary :class (css :padding-inline "12px") :data-wc "current-theme"
                               :aria {:haspopup "menu" :expanded @open?}
                               :on-click (fn [e] (.stopPropagation e) (swap! open? not))}
         [:div {:class (css :align-items :center :display :flex :gap "4px")}
          (<sub ::state/current-theme-name board-id)
          [icon {:icon :chevron-down-16}]]]
        (when @open?
          [elevated {}
           [controls/popover {:class (css :position :absolute :top "calc(100% + 6px)" :left 0 :overflow :auto :max-height "300px"
                                          :width "210px" :z-index 1)}
            (into [:div {:role :menu :data-wc "theme-list"}
                   [theme-row "Default theme" [] (pick #(flow/dispatch ::state/apply-library-theme board-id nil))]]
                  (for [t themes]
                    ^{:key (:item-id t)}
                    [theme-row (get-in t [:data :title])
                     (keep #(get-in t [:data :colors % :css-color]) (take 4 model/picker-colors))
                     (pick #(flow/dispatch ::state/apply-library-theme board-id (:item-id t)))]))]])]])))

(defn- edit-dialog* [{:keys [board-id]}]
  (r/with-let [editing (r/atom nil)]
    (let [theme (model/resolve-theme (<sub ::theme-state/theme board-id))
          changed? (<sub ::state/changes-made?)
          cancel! #(flow/dispatch ::state/cancel-editing)]
      ;; Original: agj, the modal card (bSe) with Tfj's title, Sfj, Mfj and Zfj.
      [l/prompt {:centered? true :scrim-class (css :scrollbar-gutter :stable) :on-close (fn [_] (if @editing (reset! editing nil) (cancel!)))
                 :class (css :color (v :fg-base) :padding 0 :max-width "697px" :min-width "420px" :width "100%")}
       [:div {:role :document :data-wc "edit-color-theme"
              :on-click #(when @editing (reset! editing nil))}
        [:header
         [:h1 {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "24px" :font-weight 700 :line-height 1.2 "us-d056ff45")
                          (css :padding-bottom "24px" :padding-top "40px" :text-align :center))}
          "Edit color theme"]]
        [:div {:class (css :padding-inline "48px")}
         [:div {:class (css :display :flex :justify-content :space-between)}
          [theme-list board-id]]
         [:div {:class (css :padding-top "16px" :padding-bottom "27px")}
          [:div {:class (css :display :grid :gap "8px" :grid-template-columns "repeat(auto-fit,minmax(120px,1fr))" :grid-auto-rows :auto
                             :margin-bottom "8px")}
           (for [[i k] (map-indexed vector model/picker-colors)]
             ^{:key k}
             [swatch {:theme theme :k k :small? (< i 4)
                      :on-click (fn [^js e]
                                  (.stopPropagation e)
                                  (let [r (.getBoundingClientRect (.-currentTarget e))]
                                    (reset! editing {:k k :rect {:right (.-right r) :top (.-top r) :height (.-height r)}})))}])]]
         [:div {:class (css :border-top-color (v :border-subtle) :border-top-width "1px" :border-top-style :solid :padding-top "15px"
                            :padding-bottom "40px")}
          [:div {:class (css :align-items :center :display :flex :justify-content :space-between :width "100%")}
           [tooltip {:tooltip "Save this theme to reuse on other boards" :alignment :top :distance 10}
            [button/styled-button {:size :m :variant :secondary :data-wc "save-custom-theme" :class (css :padding-inline "12px")
                                   :on-click #(flow/dispatch ::state/save-custom-theme board-id)}
             [:div {:class (css :align-items :center :display :flex :gap "8px")}
              [icon {:icon :theme-20 :width 16 :height 16}] "Save as custom theme"]]]
           [:div {:class (css :display :flex :flex-grow 1 :justify-content :flex-end :flex-shrink 0 :gap "16px")}
            [button/styled-button {:size :m :variant :secondary :class (css :min-width "116px") :on-click cancel!} "Cancel"]
            [button/styled-button {:variant :primary :size :m :disabled? (not changed?)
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
