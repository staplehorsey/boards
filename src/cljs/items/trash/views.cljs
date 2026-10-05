(ns items.trash.views
  "The Trash page: removed items with where they were and when, to restore
  or delete for good. Original: eBi, bBi, $oi, aBi, Gpi, SAi, the columns
  $Ai and the titlebar fBi/gBi (main.js:354844, 361217-361403,
  512291-512315)."
  (:require [app.pane.views :as pane-views]
            [app.views.snacks :as snacks]
            [board.actionbar.views :as actionbar]
            [board.contextbar.views.controls :as controls]
            [clojure.string :as str]
            [common.button :as button]
            [common.elevated :as elevated]
            [file.titlebar.views :as file-titlebar]
            [folder.multiselect.state :as multiselect]
            [folder.multiselect.views :as multiselect-views]
            [folder.views.grid :as grid]
            [items.state :as items]
            [items.state.ops]
            [items.trash.state :as trash]
            [items.trash.state.multiselect]
            [items.views.content :as content]
            [items.views.meta :as meta]
            [items.views.titlebar :as titlebar]
            [reagent.core :as r]
            [red.keyboard.views :as kb]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private fields
  "Original: dBi."
  {:name {:sort-label "Name"} :parent {:sort-label "Deleted from"} :removed {:sort-label "Date removed"}})

(defn- parent-cell
  "Original: the :parent column's cell."
  [{:keys [item class style]}]
  [grid/title-cell {:item (<sub ::items/item (:parent-id item))
                    :class (cx (css :padding-left "3px") class)
                    :style style}])

(defn- removed-cell
  "Original: the :removed column's cell."
  [{:keys [item]}]
  (when-let [t (get-in item [:data :removed])]
    [snacks/time-el {:unix-timestamp t :class grid/date-class} (grid/format-date t)]))

(def ^:private columns
  "Original: $Ai."
  [{:key :name :sortable? false :grid "minmax(0, 1fr)" :heading* (grid/heading "Name") :cell* grid/name-cell}
   {:key :parent :sortable? false :grid "minmax(0, 1fr)" :heading* (grid/heading "Deleted from") :cell* parent-cell}
   {:key :removed :sortable? false :grid "100px" :heading* (grid/heading "On") :cell* removed-cell}])

(defn- confirm-button
  "Original: Yoi."
  [{:keys [label on-click]}]
  [button/styled-button {:variant :primary :tint :red :size :s
                         :class (css :display :block :margin-top "5px" :margin-inline "10px" :margin-bottom "10px"
                                     :width "calc(100% - 20px)")
                         :on-click on-click}
   label])

(defn- empty-trash-button
  "Original: $oi."
  [{:keys [class style]}]
  (r/with-let [open? (r/atom false)]
    ;; The given class sets the margin, replacing the inline margin.
    [:div {:class (cx (css :user-select :none :display :flex :justify-content :flex-start)
                      (when-not class (css :margin-inline "5px"))
                      class)
           :style style}
     [:div {:class (css :position :relative)}
      [button/styled-button {:variant :secondary :tint :red :size :m
                             :on-click #(controls/toggle-on-click % open?)}
       "Empty trash"]
      [controls/popover {:class (css :top "45px" :z-index 1 :left 0) :visible? @open? :size :medium}
       [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400 :line-height 1
                              "us-65b66b62")
                         (css :text-align :center :padding-top "10px" :padding-inline "10px" :padding-bottom "5px"
                              :white-space :nowrap))}
        "This action cannot be undone."]
       [elevated/elevated {}
        [confirm-button {:label "Yes, empty trash" :on-click #(flow/dispatch :items.trash.state.multiselect/empty-trash)}]]]]]))

(defn- top-bar
  "Original: bBi."
  [pane-id]
  [:div {:class (css :padding-top "30px" :padding-inline "24px" :padding-bottom "10px" :position :relative :z-index 5
                     :display :flex :align-items :center)}
   [empty-trash-button {:class (cx (css :margin 0 :flex-grow 1)
                                   (if (<sub ::multiselect/multiselect? pane-id)
                                     (css :visibility :hidden)
                                     (css :visibility :visible)))}]
   [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400 :line-height 1
                          "us-65b66b62")
                     (css :padding-inline "7px" :height "30px" :display :flex :align-items :center :border-radius "3px"
                          :color (v :fg-base) :background-color (v :bg-subtle) :margin-left "15px" :white-space :nowrap))}
    (str "Trash" " contains items deleted by you.")]])

(defn- placeholder-row
  "A row for an item that is still loading. Original: Gpi."
  [{:keys [columns]}]
  [:div {:class grid/row-class :aria-hidden true}
   [:div {:class (css :display :grid :column-gap "7px" :width "100%")
          :style {:grid-template-columns (str/join " " (map :grid columns))}}
    (for [{:keys [key col-class col-style]} (filter :cell* columns)]
      ^{:key key}
      [:div {:class (cx (css :height "47px" :border-radius "3px" :background-color (v :bg-subtle)) col-class)
             :style col-style}])]])

(defn- trash-row
  "Original: aBi. The local library has every item, so none are fetched
  (:items.state.get/get-item)."
  [item-id]
  (let [item (<sub ::items/item item-id)]
    (cond
      (and item (items/removed? item) (not (items/deleted? item)))
      [grid/list-row {:item item :columns columns :gap 14 :no-dnd? true :allow-multiselect? true}]
      (nil? item) [placeholder-row {:columns columns}])))

(defn- shortcuts
  "Original: SAi."
  [pane-id]
  [kb/bindings {"defmod-a" #(do (flow/dispatch :items.trash.state.multiselect/select-all pane-id) true)
                "esc" #(do (flow/dispatch ::multiselect/clear-selection pane-id) true)}])

(defn- trash-content
  "Original: eBi."
  []
  (let [pane-id (:pane-id (:pane (react/use-context pane-views/pane-context)))
        _ (react/use-effect (fn [] (multiselect-views/set-offset! pane-id 10) js/undefined) #js [pane-id])
        trash (<sub ::trash/trash)]
    [:div {:class (css :position :absolute :top 0 :left 0 :width "100%" :height "100%" :overflow :auto
                       "us-4f9e728c us-4275dd15")}
     [:div {:class (css :position :absolute :top 0 :left 0 :width "100%" :height "100%" :overflow :auto
                        :background-color (v :bg-canvas) :padding-bottom "30px" :z-index 0 "us-4f9e728c us-4275dd15")}
      [shortcuts pane-id]
      [top-bar pane-id]
      [grid/items-header {:folder trash :fields fields :columns columns :gap 14}]
      (for [id (trash/pinned-item-ids trash)]
        ^{:key id} [trash-row id])]
     [:f> actionbar/action-bar {} [actionbar/help]]]))

(defmethod content/content* :trash [_ _] [:f> trash-content])

(defmethod titlebar/titlebar* :trash [{:keys [item]}]
  ;; Original: WBg :trash (fBi, gBi). The agent button (rdi) isn't local.
  [titlebar/bar {}
   [titlebar/crumb {:icon [meta/item-icon item] :class (css :margin-left "6px") :title "Trash"}]
   [:div {:class (css :align-items :center :display :flex :flex-grow 1 :flex-shrink 0 :height "100%"
                      :justify-content :flex-end)}
    [titlebar/item-type-actions* {:item item}]
    [file-titlebar/search-button]]
   [multiselect-views/banner {:item item}]])
