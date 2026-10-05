(ns multipage.views
  "The tabbed folder's chrome: its titlebar over a row of tabs, one per page,
  around the page shown. Original: multipage.views (parent-content* for
  :multipage) and the tab row. TODO(port): dragging tabs to reorder them
  (multipage.state.dnd), and the folder's tabbed layout toggle
  (folder.state.tabbed-layout)."
  (:require [common.button :as button]
            [common.icon :refer [icon]]
            [common.link :refer [link]]
            [common.tooltip :refer [tooltip]]
            [file.titlebar.views :as file-titlebar]
            [items.model :as model]
            [items.state :as items]
            [items.url]
            [items.views.content :as content]
            [items.views.meta :as meta]
            [items.views.titlebar :as titlebar]
            [multipage.state :as state]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defmethod content/wrap-in-parent-content? :multipage [_] true)

(defn- tab
  "One page. Original: the tab of the tab row."
  [page selected?]
  [link {:route (<sub :items.url/labeled-route page)
         :data-wc "multipage-tab"
         :aria-current (when selected? "page")
         :class (cx (css :display :flex :align-items :center :height "32px" :padding-inline "12px" :max-width "200px"
                         :border-top-left-radius "6px" :border-top-right-radius "6px" :white-space :nowrap
                         :overflow :hidden :text-overflow :ellipsis :cursor :pointer
                         :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 500 :line-height 1)
                    (if selected?
                      (css :background-color (v :bg-canvas) :color (v :fg-base))
                      (css :color (v :fg-subtle) "&:hover" {:background-color (v :bg-navbar-hover)})))}
   (let [label (model/item-label page)]
     (if (seq label) label "Untitled board"))])

(defn- tabs [multipage-id]
  (let [selected (<sub ::state/selected-page-id multipage-id)]
    [:div {:role :tablist
           :class (css :display :flex :align-items :flex-end :flex-shrink 0 :height "36px" :padding-inline "12px"
                       :gap "2px" :background-color (v :bg-titlebar) :overflow-x :auto)}
     (doall (for [id (<sub ::state/page-ids multipage-id)]
              ^{:key id} [tab (<sub :items.state/item id) (= id selected)]))
     [tooltip {:tooltip "Add page" :alignment :bottom :distance 8}
      [:button {:type :button :data-wc "multipage-add-page" :aria-label "Add page"
                :on-click #(flow/dispatch ::state/add-page multipage-id)
                :class (css :display :flex :align-items :center :justify-content :center :width "28px" :height "28px"
                            :margin-bottom "2px" :border-radius "4px" :color (v :fg-subtle)
                            "&:hover" {:background-color (v :bg-navbar-hover)})}
       [icon {:icon :add-16}]]]]))

(defn- multipage-titlebar [item]
  [titlebar/bar {:style {:box-shadow "none"}}
   [:div {:class (css :display :flex :align-items :center :flex 1 :min-width 0)}
    [:f> titlebar/breadcrumbs {:item item}]
    [titlebar/item-icon {:item item}]
    [:div {:class (css :display :flex :align-items :center :flex 1 :min-width 0 :width 0)}
     [titlebar/title {:item item :shrink? true}]
     (when (= :readwrite (:access item)) [titlebar/more {:item item}])]]
   [:div {:class (css :display :flex :align-items :center :flex-shrink 0)}
    [file-titlebar/search-button]]])

(defmethod titlebar/titlebar* :multipage [{:keys [item]}] [multipage-titlebar item])

;; A page inside a tabbed folder: the folder's bar and tabs over the page.
(defmethod content/parent-content* :multipage [{:keys [parent-id]} & children]
  (let [parent (<sub :items.state/item parent-id)]
    (into [:div {:class (css :display :flex :flex-direction :column :flex 1 :min-width 0 :position :relative)}
           [multipage-titlebar parent]
           [tabs parent-id]]
          [(into [:div {:class (css :display :flex :flex 1 :position :relative :min-height 0)}] children)])))

;; A tabbed folder without pages.
(defmethod content/content* :multipage [item _]
  [:div {:class (css :display :flex :flex-direction :column :flex 1 :min-width 0)}
   [tabs (:item-id item)]
   [:div {:class (css :flex 1 :display :flex :align-items :center :justify-content :center :color (v :fg-subtle))}
    [button/styled-button {:variant :primary :size :s :on-click #(flow/dispatch ::state/add-page (:item-id item))}
     "Add a page"]]])
