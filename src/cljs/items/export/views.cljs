(ns items.export.views
  "The share menu under the titlebar's Export button: a dialog with the Export
  tab (size, selection only, background, the preview, Download and Copy) and
  Print. The local build removes the original's Share and Embed tabs
  (src/bridge.js). Original: Vfi, Tfi, Pfi and ifi/qei/pei (main.js:349955,
  349893, 349848, 348626; board.share.views.download).
  TODO(port): the frames export (Wei, a zip of the frames' images) and
  Print through the original's SVG print document (Kfi/Jfi): it prints the
  PNG of the board instead."
  (:require [board.share.out :as out]
            [board.share.state.copy :as copy]
            [board.share.state.core :as core]
            [board.share.state.download :as download]
            [board.share.views.download :as download-view]
            [common.button :as button]
            [common.elevated :refer [elevated]]
            [common.icon :refer [icon]]
            [items.export.state :as export]
            [items.state]
            [items.state.select]
            [red.react :as react]
            [red.keyboard.views :as kb]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- close! [] (flow/dispatch ::export/hide-export-menu))

(defn print!
  "Prints the board image in a hidden frame. Original: the Print tab (Kfi, Jfi)."
  []
  (close!)
  (let [db @flow/app-db
        board-id (flow/sub db :items.state.select/item-id)]
    (-> (out/render-image (flow/sub db :items.state/parent-children board-id)
                          {:scale 2 :max-pixels 268435456 :color-mapping (out/color-mapping db board-id)})
        (.then (fn [blob]
                 (when blob
                   (let [url (js/URL.createObjectURL blob)
                         frame (js/document.createElement "iframe")]
                     (.setAttribute frame "style" "position:fixed;width:0;height:0;border:0")
                     (.appendChild js/document.body frame)
                     (let [doc (.-contentDocument frame)]
                       (.write doc (str "<style>@page{margin:0}body{margin:0}img{max-width:100%;max-height:100vh}</style><img src=\"" url "\">"))
                       (.close doc)
                       (set! (.-onload (.querySelector doc "img"))
                             (fn []
                               (.print (.-contentWindow frame))
                               (js/setTimeout #(do (.remove frame) (js/URL.revokeObjectURL url)) 1000)))))))))))

(defn- tab
  "One tab of the dialog. Original: Ofi."
  [{:keys [selected? on-click]} & children]
  (into [:button {:type :button :role :tab :aria-selected (boolean selected?) :on-click on-click
                  :style {:display :flex :align-items :center :position :relative :padding "12px 10px" :height "40px"
                          :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 500
                          :line-height "16px" :background-color "#0000" :border-style :none :cursor :pointer
                          :color (if selected? "var(--us-fg-base-elevated-88b39708)" "var(--us-fg-subtle-elevated-6097c6e0)")}}
         (when selected?
           [:div {:style {:position :absolute :left "10px" :right "10px" :bottom 0 :height "2px"
                          :background-color "oklch(68% .112508 184)"}}])]
        children))

(defn- row [label control]
  [:div {:style {:display :flex :align-items :center :height "20px"}}
   [:div {:style {:flex "1 1 auto"}} label]
   control])

(defn- divider []
  [:div {:style {:margin "16px 0" :height "1px" :flex "0 0 auto"
                                                  :background-color "var(--us-border-subtle-elevated-93bac843)"}}])

(defn- size-choice [n]
  (let [selected? (= n (<sub ::core/size))]
    [:button {:type :button :role :radio :aria-checked selected?
              :on-click #(flow/dispatch ::core/set-size n)
              :class (cx "us-24629d89 us-a503f212"
                      (if selected? "us-9d56a754 us-a2adb5f5" "us-714f15b5"))}
     (str n "x")]))

(defn- switch
  "A toggle. Original: SHg (the switch component) with its pinned classes."
  [{:keys [checked? disabled? on-change label]}]
  [:button (cond-> {:type :button :role :switch :aria-label label
                    :disabled disabled?
                    :on-click #(on-change (not checked?))
                    :class (cx "us-22e00d6b us-9d025e6c"
                               (cond checked? "us-093c43a6 us-c45d9500 us-142dd59f us-089367ae"
                                     disabled? "us-97631ce6"
                                     :else "us-97631ce6 us-089367ae"))}
             (not disabled?) (assoc :aria-checked (boolean checked?)))
   [:span {:aria-hidden true
           :class (cx "us-8cc3897d us-d1f477cf" (when checked? "us-add46f1e"))}]])

(def ^:private checkerboard
  {:background "repeating-conic-gradient(#475767 0% 25%, #293744 0% 50%) 0 0 / 20px 20px"})

(defn- preview []
  (let [url (<sub ::copy/image-url)
        transparent? (not (<sub ::core/include-background?))]
    [:div {:style {:margin-bottom "14px" :height "270px" :display :flex}}
     (when url
       [:img {:src url :alt ""
              :style (merge {:max-width "100%" :max-height "270px" :display :block} (when transparent? checkerboard))}])]))

(defn- copy-button []
  (let [copy-state (<sub ::copy/copy-state)]
    [button/styled-button {:variant :secondary :size :s :style {:flex "1 0 auto"}
                           :on-click #(when (= :ready copy-state) (flow/dispatch ::copy/copy))}
     (if (= :copied copy-state)
       "Copied"
       [:<> [icon {:icon :copy-as-image-20 :style {:margin-right "6px"}}] "Copy"])]))

(defn- export-tab []
  (let [selection-enabled? (<sub ::core/selection-only-enabled?)]
    [:div {:style {:display :flex :flex-direction :column :margin-top "-4px"}}
     [:div {:style {:display :flex :align-items :center :margin "-7px 0" :height "36px"}}
      [:div {:style {:flex "1 1 auto"}} "Size"]
      [:div {:role :radiogroup :class "us-f39d3886 us-9053402b us-2082a8b9"}
       [size-choice 1]
       [size-choice 2]]]
     [divider]
     [row "Selection only"
      [switch {:label nil :disabled? (not selection-enabled?) :checked? (<sub ::core/selection-only?)
               :on-change #(flow/dispatch ::core/set-selection-only %)}]]
     [divider]
     [row "Include background"
      [switch {:label nil :checked? (<sub ::core/include-background?)
               :on-change #(flow/dispatch ::core/set-include-background? %)}]]
     [divider]
     [:div {:style {:display :flex :flex-direction :column}}
      [preview]
      [:div {:style {:display :flex :gap "8px"}}
       [button/styled-button {:variant :primary :tint :green :size :s :style {:width "227px"}
                              :on-click #(flow/dispatch ::download-view/download-image)}
        [:div {:style {:display :flex :align-items :center :justify-content :center :gap "4px"}}
         [icon {:icon :download-20}] "Download"]]
       [copy-button]]]]))

(defn- share-dialog*
  "Original: Tfi."
  []
  (let [version (<sub ::core/version)]
    ;; A new dialog resets the export type, which chooses what is exported; every
    ;; change of the settings renders the preview again.
    (react/use-effect (fn [] (flow/dispatch ::download/reset-export-type)
                        (fn [] (flow/dispatch ::copy/reset-image-state)))
                      #js [])
    (react/use-effect (fn [] (when version (flow/dispatch ::copy/render-image)) js/undefined) #js [version])
    [:div {:data-wc "share-dialog"
           :style {:position :relative :width "504px" :max-width "calc(100vw - 24px)" :border-width "1px" :border-style :solid
                   :border-radius "10px" :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500
                   :line-height "19px" :color "var(--us-fg-base-elevated-88b39708)"
                   :background-color "var(--us-bg-raised-elevated-582152db)"
                   :border-color "var(--us-border-base-elevated-cff0c47f)"
                   :box-shadow "var(--us-shadow-strong-elevated-3fdf10a6)"}}
     [kb/bindings {"esc" (fn [] (close!) true)}]
     [:div {:style {:display :flex :flex-direction :column}}
      [:div {:style {:display :flex :padding "6px 10px 0" :border-bottom "1px solid var(--us-border-subtle-elevated-93bac843)"}}
       [tab {:selected? true} "Export"]
       [tab {:on-click print!} "Print" [icon {:icon :exit-right-up-12 :style {:margin-left "4px"}}]]]
      [:div {:style {:display :flex :flex-direction :column :padding "20px"}}
       [export-tab]]]]))

(defn share-dialog [] [:f> share-dialog*])

(defn export-menu
  "The dialog while the share menu is open. Original: Vfi."
  []
  (when (<sub ::export/open?)
    [elevated {}
     [:div {:style {:position :fixed :top "43px" :right "12px" :z-index 900}}
      [share-dialog]]]))
