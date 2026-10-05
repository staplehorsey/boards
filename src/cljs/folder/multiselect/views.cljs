(ns folder.multiselect.views
  "The banner of actions over a folder page's selected items. Original:
  fyi, eyi, cyi, byi, Uxi, Txi (main.js:359038-359220) and the banner
  offset (tqi, uqi; 355037)."
  (:require [app.pane.views :as pane-views]
            [board.contextbar.views.controls :as controls]
            [common.button :as button]
            [common.elevated :as elevated]
            [common.icon :refer [icon]]
            [common.shortcut :as shortcut]
            [common.tooltip :refer [tooltip]]
            [file.state.move]
            [folder.multiselect.state :as multiselect]
            [items.state]
            [items.state.access]
            [items.state.copy-move]
            [items.trash.state.multiselect]
            [items.views.copy-move :as copy-move]
            [reagent.core :as r]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]))

;; {pane-id top}: where the banner sits below the top of each pane.
;; Original: tqi.
(defonce ^:private offsets (r/atom {}))

(defn set-offset!
  "Original: uqi."
  [pane-id top]
  (swap! offsets assoc pane-id (max (or top 0) 10)))

(defn- banner-button
  "Original: Txi."
  [{:keys [disabled? last? icon-name title on-click first? tooltip-args]}]
  (let [button [:div {:disabled disabled?
                      :class (cx (css :display :flex :justify-content :center :align-items :center :padding-top "10px"
                                      :padding-right "26px" :padding-bottom "10px" :padding-left "10px")
                                 (when first? (css :border-bottom-left-radius "4px" :border-top-left-radius "4px"))
                                 (when last? (css :border-top-right-radius "4px" :border-bottom-right-radius "4px"))
                                 (when-not first? (css :border-left-color "#3a4958" :border-left-width "1px"
                                                       :border-left-style :solid))
                                 (when-not disabled? (cx (css :cursor :pointer) [(css "&:hover" {:background-color "#3a4958"})])))
                      :on-click (when-not disabled? on-click)}
                [icon {:icon icon-name :width 40 :height 40
                       :class (cx (css :color "#fff") (when disabled? (css :opacity ".6")))}]
                [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 400
                                       :line-height 1 "us-36903da7")
                                  (css :line-height "19px" :color "#fff")
                                  (when disabled? (css :opacity ".6"))
                                  (css :white-space :nowrap))}
                 title]]]
    (if tooltip-args [tooltip tooltip-args button] button)))

(defn- select-all-button
  "Original: byi."
  [parent-id pane-id]
  (let [all? (<sub ::multiselect/all-items-selected? parent-id pane-id)]
    [banner-button {:icon-name (if all? :unselect-20 :check-square-outline-20)
                    :first? true
                    :title [:span {:class (css :display :inline-block :width "83px" :text-align :center)}
                            (if all? "Unselect all" "Select all")]
                    :tooltip-args {:shortcut (if all? ["Esc"] [(first (shortcut/key-labels "defmod")) "A"])
                                   :alignment :bottom :distance 10}
                    :on-click (fn []
                                (if all?
                                  (flow/dispatch ::multiselect/clear-selection pane-id)
                                  (flow/dispatch ::multiselect/select-all parent-id pane-id)))}]))

(defn- delete-button
  "Original: Uxi."
  [parent-id pane-id]
  [banner-button {:icon-name :delete-outline-20
                  :last? true
                  :title "Delete"
                  :disabled? (not (<sub ::multiselect/can-delete? pane-id))
                  :tooltip-args {:shortcut [(if shortcut/mac? "⌫" "Delete")] :alignment :bottom :distance 10}
                  :on-click #(flow/dispatch ::multiselect/delete-selected-items parent-id pane-id)}])

(defn- picker
  "The destination picker for the selected items. Original: Vxi."
  [{:keys [parent-id action pane-id] :as props}]
  (let [parent (<sub :items.state/item parent-id)]
    [copy-move/picker (assoc props
                             :class (css :top "65px" :left "50%")
                             :style {:transform (str "translateX(-" 153 "px)")}
                             :title (case action :copy "Copy to" :move "Move to")
                             :show-on-top (when (= action :copy) parent)
                             :action-f (fn [target workspace]
                                         (flow/dispatch (case action
                                                          :copy ::multiselect/copy-multiselected-items
                                                          :move :file.state.move/move-multiselected-files)
                                                        workspace (:item-id target) pane-id))
                             :excluded-ancestor-ids (set (<sub ::multiselect/selected-item-ids pane-id)))]))

(defn- picker-button
  "Original: Wxi. (Its command, CV, needs the command palette, not ported.)"
  [{:keys [title icon disabled? open-] :as props}]
  [:div {:class (css :position :relative)}
   [banner-button {:icon-name icon :title title :disabled? disabled?
                   :on-click #(controls/show-popup! % open- items.state.copy-move/picker-id :hide-on-escape? true)}]
   (when @open- [picker props])])

(defn- move-button
  "Original: $xi."
  [parent-id pane-id]
  (r/with-let [open- (r/atom false)]
    (let [workspaces (seq (<sub :workspace.state.get/authed-editor-workspaces))
          disabled? (not (and (or (<sub ::multiselect/selected-items-readwrite? pane-id)
                                  (<sub :items.state.access/can-move-from? parent-id))
                              workspaces))]
      [picker-button {:exclude-parent-ids (<sub ::multiselect/selected-item-ids pane-id) :open- open-
                      :exclude-library? (<sub ::multiselect/folder-selected? parent-id pane-id)
                      :icon :move-to-20 :title "Move" :parent-id parent-id :action :move :pane-id pane-id
                      :disabled? disabled?}])))

(defn- copy-button
  "Original: Yxi."
  [parent-id pane-id]
  (r/with-let [open- (r/atom false)]
    [picker-button {:exclude-parent-ids (<sub ::multiselect/selected-item-ids pane-id) :open- open-
                    :exclude-library? (<sub ::multiselect/folder-selected? parent-id pane-id)
                    :icon :copy-20 :title "Copy" :parent-id parent-id :action :copy :pane-id pane-id
                    :disabled? (not (seq (<sub :workspace.state.get/authed-editor-workspaces)))}]))

(defn- actions
  "Original: cyi (multiselect-actions* :default)."
  [parent-id pane-id]
  [:div {:class (css :display :flex :align-items :center)}
   [select-all-button parent-id pane-id]
   [move-button parent-id pane-id]
   [copy-button parent-id pane-id]
   [delete-button parent-id pane-id]])

(defn- confirm-popover
  "Original: UAi (with Yoi)."
  [open? on-confirm]
  [controls/popover {:class (css :top "65px" :left "50%" :transform "translate(-50%)" "us-e8150d53") :visible? @open?
                     :size :medium}
   [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400 :line-height 1
                          "us-65b66b62")
                     (css :text-align :center :padding-top "5px" :padding-inline "10px" :padding-bottom "10px"
                          :white-space :nowrap))}
    "This action cannot be undone."]
   [elevated/elevated {}
    [button/styled-button {:variant :primary :tint :red :size :s
                           :class (css :display :block :margin-top "5px" :margin-inline "10px" :margin-bottom "10px"
                                       :width "calc(100% - 20px)")
                           :on-click on-confirm}
     "Yes, Delete"]]])

(defn- trash-delete-button
  "Original: WAi."
  [pane-id]
  (r/with-let [open? (r/atom false)]
    [:div {:class (css :position :relative)}
     [banner-button {:icon-name :delete-outline-20 :last? true :title "Delete Permanently"
                     :on-click #(controls/toggle-on-click % open?)}]
     [confirm-popover open? #(flow/dispatch :items.trash.state.multiselect/perm-delete-selected-items pane-id)]]))

(defn- trash-actions
  "Original: YAi (XAi, TAi, WAi)."
  [pane-id]
  (let [all? (<sub :items.trash.state.multiselect/all-items-selected? pane-id)]
    [:<>
     [banner-button {:icon-name (if all? :unselect-20 :check-square-outline-20)
                     :first? true
                     :title [:span {:class (css :display :inline-block :width "83px" :text-align :center)}
                             (if all? "Unselect all" "Select all")]
                     :on-click (fn []
                                 (if all?
                                   (flow/dispatch ::multiselect/clear-selection pane-id)
                                   (flow/dispatch :items.trash.state.multiselect/select-all pane-id)))}]
     [banner-button {:icon-name :restore-20 :title "Restore"
                     :on-click #(flow/dispatch :items.trash.state.multiselect/restore-selected-items pane-id)}]
     [trash-delete-button pane-id]]))

(defn- banner*
  "Original: eyi."
  [{:keys [item]}]
  (let [pane-id (:pane-id (:pane (react/use-context pane-views/pane-context)))
        top (get @offsets pane-id 10)]
    (when (<sub ::multiselect/show-multiselect-banner? pane-id)
      [:div {:class (css :align-items :center :display :flex :justify-content :center :left 0 :pointer-events :none
                         :position :absolute :width "100%" :z-index 799)
             :style {:top top}}
       [:menu {:class (css :flex-basis 0 :flex-grow 0 :display :flex :justify-content :center :border-radius "4px"
                           :background-color "oklch(33% .029558 248)" :box-shadow "0 2px 8px #00000040"
                           :pointer-events :auto)}
        ;; Original: multiselect-actions* (dyi), by view.
        (if (= :trash (:item-type item))
          [trash-actions pane-id]
          [actions (:item-id item) pane-id])]])))

(defn banner
  "Original: fyi."
  [props]
  [:f> banner* props])
