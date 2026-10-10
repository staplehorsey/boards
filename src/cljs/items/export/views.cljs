(ns items.export.views
  "The share menu under the titlebar's Export button: a dialog with the Export
  tab (size, selection only, background, the preview, Download and Copy) and
  Print. The local build removes the original's Share and Embed tabs
  (src/bridge.js). Original: Vfi, Tfi, Pfi and ifi/qei/pei (main.js:349955,
  349893, 349848, 348626; board.share.views.download).
  Print is board.print.state, the original's SVG print document (KRf)."
  (:require [account.state.user]
            [app.api]
            [app.root.state]
            [board.print.state :as print-state]
            [board.views.embed :as embed]
            [items.state.access]
            [board.share.state.copy :as copy]
            [board.share.state.core :as core]
            [board.share.state.download :as download]
            [board.share.views.download :as download-view]
            [common.button :as button]
            [common.elevated :refer [elevated]]
            [common.select :as select]
            [common.icon :refer [icon]]
            [items.export.state :as export]
            [items.share.state]
            [items.state]
            [items.state.select]
            [red.react :as react]
            [red.keyboard.views :as kb]
            [uni.core :refer [css cx]]
            [common.loader :as loader]
            [uni.flow :as flow :refer [<sub]]))

(defn- close! [] (flow/dispatch ::export/hide-export-menu))

(defn print!
  "Prints the board through its SVG print document. Original: the Print tab (Pfi
  calling KRf)."
  []
  (close!)
  (print-state/print-board! (flow/sub @flow/app-db :items.state.select/item-id)))

(defn tab
  "One tab of the dialog. Original: Ofi."
  [{:keys [selected? on-click disabled?]} & children]
  (into [:button {:type :button :role :tab :aria-selected (boolean selected?) :on-click on-click :disabled disabled?
                  :style {:display :flex :align-items :center :position :relative :padding "12px 10px" :height "40px"
                          :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 500
                          :line-height "16px" :background-color "#0000" :border-style :none :cursor (if disabled? :default :pointer) :opacity (if disabled? 0.5 1)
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

(defn switch
  "A toggle. Original: SHg (the switch component) with its pinned classes.
  Without `on-change` it only shows the state, for a row that toggles it
  when clicked anywhere (the share menu's link options, SHg)."
  [{:keys [checked? disabled? on-change label data-wc]}]
  [:button (cond-> {:type :button :role :switch :aria-label label :data-wc data-wc
                    :disabled disabled?
                    :on-click (when on-change #(on-change (not checked?)))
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
    ;; As tall as the image, up to 270px. Original: Tei.
    [:div {:style {:margin-bottom "14px"}}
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

(defn- export-type-row
  "Export as a board or as its frames. Original: Xei."
  []
  [:div {:style {:display :flex :align-items :center :justify-content :space-between :margin "16px 0"}}
   "Export as"
   [select/select {:size :s :value (<sub ::core/export-type)
                   :options [{:value :board :label "Board"} {:value :frames :label "Frames"}]
                   :on-change #(flow/dispatch ::core/set-export-type %)}]])

(defn- error-message
  "Original: sei."
  []
  [:div {:style {:display :flex :align-items :center :flex-direction :column :text-align :center :font-size "14px"}}
   "Something went wrong and we couldn't export your board."
   [:div {:style {:font-size "13px" :color "var(--us-fg-subtle-elevated-6097c6e0)" :margin "8px 0 0"}}
    "Have a look at "
    [:a {:href "https://legacy.invalid/learn/imports-exports/exporting-from-boards#what-to-do-if-my-export-fails"
         :target "_blank" :style {:color "oklch(68% .112508 184)"}}
     "this support article"]
    " for possible solutions to the issue."]])

(defn- frames-download
  "Download, or how far the export is. Original: gfi (with ffi)."
  []
  (if-let [progress (<sub ::core/download-progress)]
    [:div {:style {:position :relative :overflow :hidden :height "36px" :border-radius "6px" :margin-top "16px"
                   :text-align :center :line-height "36px" :background-color "var(--us-bg-subtle-elevated-a46dd303)"}}
     [:div {:style {:position :absolute :top 0 :left 0 :height "100%" :width (str (* 100 progress) "%")
                    :background-color "oklch(68% .112508 184 / .3)"}}]
     [:span {:style {:position :relative}} "Preparing export\u2026"]]
    [button/styled-button {:variant :primary :tint :green :size :s :style {:width "100%" :margin-top "16px"}
                           :on-click #(flow/dispatch ::download-view/download-frames)}
     [:div {:style {:display :flex :align-items :center :justify-content :center :gap "4px"}}
      [icon {:icon :download-20}] "Download"]]))

(defn- export-tab []
  (let [board-id (<sub :items.state.select/item-id)
        frames? (= :frames (<sub ::core/export-type))
        selection-enabled? (if frames? (<sub ::core/frames-selection-enabled? board-id) (<sub ::core/selection-only-enabled?))]
    [:div {:style {:display :flex :flex-direction :column :margin-top "-4px"}}
     (when (<sub ::core/has-frames? board-id)
       [:<> [export-type-row] [divider]])
     [:div {:style {:display :flex :align-items :center :margin "-7px 0" :height "36px"}}
      [:div {:style {:flex "1 1 auto"}} "Size"]
      [:div {:role :radiogroup :class "us-f39d3886 us-9053402b us-2082a8b9"}
       [size-choice 1]
       [size-choice 2]]]
     [divider]
     [row "Selection only"
      [switch {:label nil :disabled? (not selection-enabled?) :checked? (and selection-enabled? (<sub ::core/selection-only?))
               :on-change #(flow/dispatch ::core/set-selection-only %)}]]
     [divider]
     (if frames?
       [row "Content only"
        [switch {:label nil :checked? (<sub ::core/frames-content-only?)
                 :on-change #(flow/dispatch ::core/set-frames-content-only? %)}]]
       [row "Include background"
        [switch {:label nil :checked? (<sub ::core/include-background?)
                 :on-change #(flow/dispatch ::core/set-include-background? %)}]])
     (if frames?
       [frames-download]
       [:<>
        [divider]
        ;; The preview with Download and Copy under it, or, if it could not be drawn, the error
        ;; in its place; a loader while it is drawn. Original: Uei (Tei, sei, $S).
        (cond
          (<sub ::copy/image-url)
          [:div {:style {:display :flex :flex-direction :column}}
           [preview]
           [:div {:style {:display :flex :gap "8px"}}
            [button/styled-button {:variant :primary :tint :green :size :s :style {:width "227px"}
                                   :on-click #(flow/dispatch ::download-view/download-image)}
             [:div {:style {:display :flex :align-items :center :justify-content :center :gap "4px"}}
              [icon {:icon :download-20}] "Download"]]
            [copy-button]]]
          (<sub ::copy/image-error?)
          [:div {:style {:margin-top "16px"}} [error-message]]
          :else
          [:div {:style {:height "120px"}} [loader/centered {}]])])
     (when (<sub ::core/export-error?)
       [:div {:style {:margin-top "16px"}} [error-message]])]))

(declare tab-bar)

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
      (let [item (<sub :items.state.select/item)
            item-id (:item-id item)]
        (if (app.api/server-mode?)
          ;; With a server the menu also has Share and Embed, as the original's (the local build's
          ;; bridge removes them).
          [tab-bar {:active :export :item-id item-id
                    :share? (and (<sub :items.state.access/can-write-content? item-id)
                                 (not (:visitor? (<sub :account.state.user/user))))
                    :embed? (embed/embeddable? item)}]
          [:div {:style {:display :flex :padding "6px 10px 0" :border-bottom "1px solid var(--us-border-subtle-elevated-93bac843)"}}
           [tab {:selected? true} "Export"]
           [tab {:on-click print! :disabled? (not (<sub ::core/can-export? item-id))} "Print" [icon {:icon :exit-right-up-12 :style {:margin-left "4px"}}]]]))
      [:div {:style {:display :flex :flex-direction :column :padding "20px"}}
       [export-tab]]]]))

(defn share-dialog [] [:f> share-dialog*])

(defn menu-card
  "The share menu's card under the titlebar's buttons: 504px wide, the
  elevated raised background, border and shadow. Original: Vfi's Z2 (504px)
  holding Tfi's AQ."
  [{:keys [id role aria-label data-wc]} & children]
  [:div {:class (css :position :fixed :top "43px" :right "12px" :z-index 900)}
   [elevated {}
    (into [:div {:id id :role role :aria-label aria-label :data-wc data-wc
                 :style {:position :relative :width "504px" :max-width "calc(100vw - 24px)"
                         :max-height "calc(100vh - 55px)" :overflow-y :auto :box-sizing :border-box
                         :border-width "1px" :border-style :solid
                         :border-radius "10px" :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500
                         :line-height "19px" :color "var(--us-fg-base-elevated-88b39708)"
                         :background-color "var(--us-bg-raised-elevated-582152db)"
                         :border-color "var(--us-border-base-elevated-cff0c47f)"
                         :box-shadow "var(--us-shadow-strong-elevated-3fdf10a6)"}}]
          children)]])

(defn tab-bar
  "The share menu's tabs: Share and Embed with a server, Export and Print for
  a board. `active` is the open one; the others open their own part of the
  menu in its place. Original: Pfi."
  [{:keys [active item-id share? embed?]}]
  (let [can-export? (<sub ::core/can-export? item-id)
        go (fn [tab]
             (flow/dispatch ::export/hide-export-menu)
             (flow/dispatch :app.root.state/close-modal)
             (if (= :export tab)
               (flow/dispatch ::export/show-export-menu)
               (flow/dispatch :items.share.state/show-share-menu item-id {:initial-tab tab})))]
    [:div {:role :tablist
           :style {:display :flex :padding "6px 10px 0" :border-bottom "1px solid var(--us-border-subtle-elevated-93bac843)"}}
     (when share? [tab {:selected? (= :share active) :on-click #(go :share)} "Share"])
     [tab {:selected? (= :export active) :on-click #(go :export)} "Export"]
     (when embed? [tab {:selected? (= :embed active) :on-click #(go :embed)} "Embed"])
     [tab {:on-click (fn [] (flow/dispatch :app.root.state/close-modal) (print!)) :disabled? (not can-export?)}
      "Print" [icon {:icon :exit-right-up-12 :style {:margin-left "4px"}}]]]))

(defn export-menu
  "The dialog while the share menu is open. Original: Vfi."
  []
  (when (<sub ::export/open?)
    [elevated {}
     [:div {:style {:position :fixed :top "43px" :right "12px" :z-index 900}}
      [share-dialog]]]))
