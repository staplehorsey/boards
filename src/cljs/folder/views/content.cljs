(ns folder.views.content
  "A folder page: the create buttons, then the folder's items as a grid of
  cards, with the action bar in the corner. Original: folder.views.content
  (JPi/IPi, main.js:365440-365505; Eqi, Fqi, Gqi at 505366-508370)."
  (:require [app.pane.views :as pane-views]
            [board.actionbar.views :as actionbar]
            [folder.multiselect.state :as multiselect]
            [folder.views.grid :as grid]
            [folder.state]
            [folder.views.titlebar]
            [items.explorer.create.views :as create]
            [items.explorer.state :as explorer]
            [items.state :as items]
            [items.state.access]
            [items.views.content :as content]
            [navbar.views.items :as nav-items]
            [reagent.core :as r]
            [red.content-size]
            [red.keyboard.views :as kb]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private drop-zone-class (str (gensym "drop-zone")))

(defn- drop-zone
  "Accepts files dropped from the desktop. Original: Eqi."
  [{:keys [data-wc]} & children]
  ;; TODO(port): the drag handlers (Aid, ppi upload) and the drop highlight (qpi).
  [:div {:class (cx drop-zone-class (css :position :relative) "us-4f9e728c us-4275dd15")
         :data-wc data-wc}
   (into [:<>] children)])

(defn- scroll-container
  "Original: Fqi."
  [{:keys [class style]} & children]
  (r/with-let [_ (flow/dispatch-sync ::explorer/reset-rendered-items)]
    ;; TODO(port): loading more items near the ends (wai/xai, throttled by 50ms).
    [:div {:class class :style style}
     (into [:<>] children)]))

(defn- dnd-container
  "Original: Gqi (around CCe, the explorer's drop target)."
  [{:keys [item]} & children]
  ;; TODO(port): dropping items onto the folder (:items.dnd.navitem.state/on-folder-drop).
  (into [nav-items/dnd-item {:item item :draggable? false :class (css :padding 0 :height "100%")}] children))

(defn- shortcuts
  "Select all, clear the selection, delete it. Original: hpi."
  [item-id]
  (let [pane-id (:pane-id (:pane (react/use-context pane-views/pane-context)))]
    [kb/bindings {"defmod-a" #(do (flow/dispatch ::multiselect/select-all item-id pane-id) true)
                  "esc" #(when @(flow/subscribe ::multiselect/multiselect? pane-id)
                           (flow/dispatch ::multiselect/clear-selection pane-id)
                           true)
                  ;; TODO(port): deleting the selected items
                  ;; (:folder.multiselect.state/delete-selected-items) needs
                  ;; :items.state.ops/remove-item.
                  }]))

(defn- folder-content
  "Original: IPi."
  [{:keys [item]}]
  ;; TODO(port): the multiselect banner offset (uqi) and the notices (api).
  (let [item-id (:item-id item)
        allow-multiselect? (and (<sub :items.state.access/can-move-from? item-id) (not (<sub :red.content-size/mini?)))]
    [drop-zone {:item item :data-wc "folder-content"}
     [:f> shortcuts item-id]
     [scroll-container {:class (css :display :flex :flex-direction :column :position :absolute :top 0 :left 0
                                    :width "100%" :height "100%" :overflow :auto "us-4f9e728c us-4275dd15")}
      [create/create-row item-id]
      [:div {:class (css :display :flex :flex 1 :flex-direction :column :height :max-content :position :relative)}
       [dnd-container {:item item}
        [grid/folder-items {:folder item :allow-multiselect? allow-multiselect?
                            :class (css :margin-top "12px" :margin-bottom "80px")}]]]]]))

(defn folder
  "Original: JPi."
  [{:keys [section]}]
  [:<>
   (when-let [item-id (:item-id section)]
     (if (<sub ::items/children-loaded? item-id)
       ^{:key item-id} [folder-content {:item section}]
       ^{:key "loading"} [:<>]))
   [:f> actionbar/action-bar {} [actionbar/help]]])

;; Original: content* :folder (Mqi, main.js:355147). Tabbed folders
;; (loaded-folder-content* by :folder.state.tabbed-layout/display-layout)
;; aren't ported; every folder shows its items (Kqi).
(defmethod content/content* :folder [item _]
  [:<>
   (if (<sub ::items/children-loaded? (:item-id item))
     ^{:key (:item-id item)} [folder-content {:item item}]
     ^{:key "loading"} [:<>])
   [:f> actionbar/action-bar {} [actionbar/help]]])
