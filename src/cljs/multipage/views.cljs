(ns multipage.views
  "The tabbed folder's chrome: its titlebar over a row of tabs, one per page,
  around the page shown. Original: multipage.views (parent-content* for
  :multipage) and the tab row. Tabs are dragged along the row to
  reorder them (multipage.state.dnd: the dragged tab follows the pointer and
  lands after the tabs it passed; the original also animates the others)."
  (:require [ai.chat.state]
            [common.button :as button]
            [common.icon :refer [icon]]
            [common.menu :as menu]
            [common.link :refer [link]]
            [common.tooltip :refer [tooltip]]
            [board.template.state]
            [file.state.create]
            [file.titlebar.views :as file-titlebar]
            [items.model :as model]
            [items.state]
            [items.url]
            [items.views.content :as content]
            [folder.state.tabbed-layout]
            [items.views.meta]
            [items.new.state.actions]
            [items.views.titlebar :as titlebar]
            [multipage.state :as state]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defmethod content/wrap-in-parent-content? :multipage [_] true)

(def ^:private add-options
  "What a new page can be. Original: the new-tab menu oxi (folder-new-tab):
  Board, Doc, Folder, From template, and Ask agent... where the agent is
  (mxi, ask-agent-available?)."
  [{:title "Board" :icon :file-outline-board-20
    :on-click #(flow/dispatch ::state/add-page %)}
   {:title "Doc" :icon :file-doc-outline-2-20
    :on-click #(flow/dispatch :file.state.create/create-file-in % :page nil {:from :multipage-tabs})}
   {:title "Folder" :icon :folder-outline-20
    :on-click #(flow/dispatch :items.new.state.actions/new-folder {:parent-id % :from :multipage-tabs})}
   {:title "From template" :icon :template-20
    :on-click #(flow/dispatch :board.template.state/open-template-dialog {:location-id %})}
   {:title "Ask agent..." :icon :ask-ai-outline-20 :agent? true
    :on-click #(flow/dispatch :ai.chat.state/ask-agent {:parent-id % :from :multipage-tabs})}])

(defn- add-menu [multipage-id close!]
  (let [agent? (<sub :ai.chat.state/ask-agent-available?)]
    [:<>
     [:div {:style {:position :fixed :inset 0 :z-index 10} :on-click close!}]
     [:div {:role :menu :data-wc "folder-new-tab"
            :style {:position :absolute :top "32px" :left 0 :z-index 11 :width "160px" :padding "4px" :border-radius "8px"
                    :background-color "var(--us-bg-base-4315fdef)" :border "1px solid var(--us-border-base-1a2a8605)"
                    :box-shadow "0 4px 16px rgba(15,18,21,.12)"}}
      (for [{:keys [title icon on-click] :as o} add-options
            :when (or agent? (not (:agent? o)))]
        ^{:key title}
        [menu/menu-item {:icon icon :title title
                         :on-click #(do (close!) (on-click multipage-id))}])]]))

(defn- add-page-button
  "The + after the tabs opens what to add. Original: qxi (the new-tab button
  and its menu)."
  [multipage-id]
  (r/with-let [open? (r/atom false)]
    [:div {:style {:position :relative}}
     [tooltip {:tooltip "Add page" :alignment :bottom :distance 8}
      [:button {:type :button :data-wc "multipage-add-page" :aria-label "Add page" :aria-haspopup :menu :aria-expanded @open?
                :on-click #(swap! open? not)
                :class (css :display :flex :align-items :center :justify-content :center :width "28px" :height "28px"
                            :margin-bottom "2px" :border-radius "4px" :color (v :fg-subtle)
                            "&:hover" {:background-color (v :bg-navbar-hover)})}
       [icon {:icon :add-16}]]]
     (when @open? [add-menu multipage-id #(reset! open? false)])]))

(defn- tab
  "One page. Original: the tab of the tab row. A tab of a writable folder is
  dragged along the row (`drag`, see `tabs`)."
  [page selected? drag writable? on-down]
  (let [dragging? (= (:item-id page) (:id @drag))]
    [link {:route (<sub :items.url/labeled-route page)
           :data-wc "multipage-tab"
           :data-item-id (str (:item-id page))
           :draggable false
           :aria-current (when selected? "page")
           :should-route-f (fn [_] (not (:moved? @drag)))
           :on-mouse-down (when writable? #(on-down % (:item-id page)))
           :style (when dragging? {:transform (str "translateX(" (:dx @drag) "px)") :z-index 2 :position :relative
                                   :cursor :grabbing :pointer-events :none})
           :class (cx (css :display :flex :align-items :center :height "32px" :padding-inline "12px" :max-width "200px"
                           :border-top-left-radius "6px" :border-top-right-radius "6px" :white-space :nowrap
                           :overflow :hidden :text-overflow :ellipsis :cursor :pointer :user-select :none
                           :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 500 :line-height 1)
                      (if selected?
                        (css :background-color (v :bg-canvas) :color (v :fg-base))
                        (css :color (v :fg-subtle) "&:hover" {:background-color (v :bg-navbar-hover)})))}
     (let [label (model/item-label page)]
       (if (seq label) label "Untitled board"))]))

(defn- drop-index
  "Where the dragged tab lands: after the other tabs whose centers it has
  passed. Original: multipage.state.dnd/sibling-index."
  [{:keys [id dx centers]}]
  (let [own (get centers id)
        center (+ own dx)]
    (count (filter #(< (val %) center) (dissoc centers id)))))

(defn- tabs [multipage-id]
  (r/with-let [drag (r/atom nil)
               row (atom nil)
               move! (fn [^js e]
                       (when-let [{:keys [x0]} @drag]
                         (let [dx (- (.-clientX e) x0)]
                           (swap! drag assoc :dx dx :moved? (or (:moved? @drag) (< 4 (js/Math.abs dx)))))))
               up! (fn up! [_]
                     (js/window.removeEventListener "mousemove" move!)
                     (js/window.removeEventListener "mouseup" up!)
                     (let [d @drag]
                       (when (:moved? d)
                         (flow/dispatch ::state/move-page (:id d) (drop-index d)))
                       ;; The click that ends the drag must not open the tab.
                       (js/setTimeout #(reset! drag nil) 0)
                       (when d (swap! drag assoc :id nil :dx 0))))
               down! (fn [^js e id]
                       (when (zero? (.-button e))
                         (let [centers (into {}
                                             (for [^js el (array-seq (.querySelectorAll @row "[data-wc=multipage-tab]"))
                                                   :let [r (.getBoundingClientRect el)]]
                                               [(uuid (.getAttribute el "data-item-id")) (+ (.-left r) (/ (.-width r) 2))]))]
                           (reset! drag {:id id :x0 (.-clientX e) :dx 0 :moved? false :centers centers})
                           (js/window.addEventListener "mousemove" move!)
                           (js/window.addEventListener "mouseup" up!))))]
    (let [selected (<sub ::state/selected-page-id multipage-id)
          writable? (= :readwrite (:access (<sub :items.state/item multipage-id)))]
      [:div {:role :tablist :ref #(reset! row %)
             :class (css :display :flex :align-items :flex-end :flex-shrink 0 :height "36px" :padding-inline "12px"
                         :gap "2px" :background-color (v :bg-titlebar) :overflow-x :auto)}
       (doall (for [id (<sub ::state/page-ids multipage-id)]
                ^{:key id} [tab (<sub :items.state/item id) (= id selected) drag writable? down!]))
       [add-page-button multipage-id]])))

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
    [:div {:style {:display :flex :gap "8px"}}
     [button/styled-button {:variant :primary :size :s :on-click #(flow/dispatch ::state/add-page (:item-id item))}
      "Add a page"]
     ;; Original: the new-tab view's Ask agent... (mxi), where the agent is.
     (when (<sub :ai.chat.state/ask-agent-available?)
       [button/styled-button {:variant :secondary :size :s :data-wc "multipage-ask-agent"
                              :on-click #(flow/dispatch :ai.chat.state/ask-agent {:parent-id (:item-id item) :from :multipage-tabs})}
        "Ask agent..."])]]])
