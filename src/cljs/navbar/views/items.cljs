(ns navbar.views.items
  "Rows in the navbar tree: section headers, items (boards, folders…) with
  their nested children, and link rows such as Trash.
  Original: navbar.views.items (main.js:247323-247950, 463622-464025)."
  (:require [clojure.string]
            [items.new.state]
            [app.context-menu.state]
            [app.context-menu.views]
            [app.pane.layout.state]
            [app.pane.views :as pane-views]
            [common.button :as button]
            [common.elevated :as elevated]
            [common.hover :refer [hoverable]]
            [common.icon :refer [icon]]
            [common.link :refer [link]]
            [common.masked-text :refer [masked-text]]
            [common.tooltip :refer [tooltip]]
            [items.dnd.navitem.state]
            [items.dnd.state]
            [items.model :as model]
            [items.model.tree :as tree]
            [items.state]
            [items.state.access]
            [items.state.rename]
            [items.state.select]
            [items.state.tree]
            [items.trash.state]
            [items.url]
            [items.views.meta :as meta]
            [navbar.state]
            [navbar.views.context-menu]
            [red.platform :as platform]
            [red.react :as react]
            [red.router]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow]
            [workspace.state.get]
            [workspace.state.section]))

(def ^:private title-color meta/title-color)
(def ^:private display-label meta/display-label)

;; ---------------------------------------------------------------------------
;; Drag-and-drop wrapper (original CCe)

(defn- arrow
  "The arrow pointing into the row that would receive a drop. Original: aBe."
  []
  [:svg {:width 10 :height 12 :class (css :position :absolute :left "-12px" :top "50%" :transform "translateY(-50%)")}
   [:polyline {:points "1,1.5 7.5,5.5 1,10.5" :stroke-width 2 :stroke-linejoin :round :stroke-linecap :round
               :class (css :fill (v :bg-navbar) :stroke (v :fg-accent-blue-elevated))}]])

(defn- into-indicator
  "The box around the row that would receive a drop. Original: cBe."
  []
  [:div {:class (cx (css :position :absolute :top "1px" :left 0 :bottom "1px" :width "100%" :z-index 1 :border-radius "4px"
                         :pointer-events :none)
                    (css :border-color (v :fg-accent-blue-elevated) :border-width "2px" :border-style :solid))}
   [arrow]])

(defn- visible-descendant-count
  "How many rows the open item's children take up below it. Original: dBe."
  [item-id]
  (let [item (flow/<sub :items.state/item item-id)
        ids (when (and item (flow/<sub :navbar.state/item-expanded? item))
              (flow/<sub :items.state.tree/ordered-child-ids-with-limit item-id 50))]
    (if (pos? (count ids))
      (reduce + (count ids) (map visible-descendant-count ids))
      0)))

(defn- line-indicator
  "The line where a dropped item would go, before or after the row.
  Original: eBe."
  [item-id]
  (when-let [top (cond (flow/<sub :items.dnd.navitem.state/target-before-item-id? item-id) -4
                       (flow/<sub :items.dnd.navitem.state/target-after-item-id? item-id)
                       (+ 30 (* 34 (visible-descendant-count item-id))))]
    [:div {:class (css :position :absolute :left "-8px" :width "calc(100% + 8px)" :height "8px" :z-index 1 :pointer-events :none)
           :style {:top top}}
     [:div {:class (css :position :absolute :top "3px" :left 0 :width "100%" :height "2px"
                        :background-color (v :fg-accent-blue-elevated))}]
     [:div {:class (cx (css :position :absolute :top 0 :left 0 :width "8px" :height "8px")
                       (css :border-color (v :fg-accent-blue-elevated) :border-width "2px" :border-style :solid)
                       (css :background-color (v :bg-navbar) :border-radius "4px"))}]]))

(defn drop-indicator
  "Where a drop would go, for the navbar's rows. Original: fBe."
  [item-id]
  (if (flow/<sub :items.dnd.navitem.state/target-parent-item-id? item-id)
    [into-indicator]
    [line-indicator item-id]))

(defn- pointer-fraction
  "Where the pointer is in `el`, as fractions of its width and height.
  Original: AYa."
  [^js e ^js el]
  (let [rect (.getBoundingClientRect el)
        w (.-width rect) h (.-height rect)]
    {:x (if (zero? w) 0 (/ (- (.-clientX e) (.-left rect)) w))
     :y (if (zero? h) 0 (/ (- (.-clientY e) (.-top rect)) h))}))

(defn- set-drag-image!
  "Shows `labels` (with the icon of the dragged row) as the image dragged
  along. Original: jBe/iBe/lBe."
  [^js e ^js source labels]
  (let [node (js/document.createElement "div")
        icon (some-> source (.querySelector "svg") (.cloneNode true))
        text-style "font-size:15px;line-height:18px;font-weight:500;padding:8px 10px 8px 0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap"]
    (set! (.. node -style -cssText)
          "position:absolute;top:-1000px;left:-1000px;max-width:300px;border-radius:4px;white-space:nowrap;overflow:hidden;background:var(--bg-raised)")
    (doseq [label (take 5 labels)]
      (let [row (js/document.createElement "div")
            span (js/document.createElement "div")]
        (set! (.. row -style -cssText) "display:flex;overflow:hidden")
        (when icon
          (let [holder (js/document.createElement "div")]
            (set! (.. holder -style -cssText) "width:30px;height:34px;padding:7px 0 8px 7px;flex-shrink:0;display:flex;overflow:hidden")
            (.appendChild holder (.cloneNode icon true))
            (.appendChild row holder)))
        (set! (.. span -style -cssText) text-style)
        (set! (.-textContent span) label)
        (.appendChild row span)
        (.appendChild node row)))
    (when (> (count labels) 5)
      (let [more (js/document.createElement "div")]
        (set! (.. more -style -cssText) (str text-style ";padding-left:10px"))
        (set! (.-textContent more) (str "+ " (- (count labels) 4) " more"))
        (.appendChild node more)))
    (.appendChild js/document.body node)
    (.setDragImage (.-dataTransfer e) node 0 0)
    (js/setTimeout #(.remove node))))

(defn- dnd-item*
  "Wraps a row or card that can be dragged and that items can be dropped on.
  `could-accept-drop?` rows take part in the drop target logic of
  :items.dnd.navitem.state, with the `context` they belong to; `draggable?`
  ones start a drag of the item, or of the selection when it is in
  `get-multi-item-ids`' result. Original: CCe."
  [{:keys [item class style track-hover? draggable? could-accept-drop? context context-only? on-drop can-accept-drop-f
           get-multi-item-ids indicator highlight* direction]}
   children]
  (let [touching (react/use-ref false)
        el-ref (react/use-ref nil)
        pane-id (:pane-id (:pane (react/use-context pane-views/pane-context)))
        item-id (:item-id item)
        indicator (or indicator highlight* drop-indicator)
        ;; Read when the event fires, not while rendering.
        drag-state #(flow/sub @flow/app-db :items.dnd.navitem.state/drag-state)
        accepts-drop? #(flow/sub @flow/app-db :items.dnd.navitem.state/accepts-drop?)
        outer (cond-> {}
                could-accept-drop?
                (assoc :ref (fn [el] (when el (set! (.-current el-ref) el)))
                       :on-drag-over (fn [^js e]
                                       (when (drag-state)
                                         (.preventDefault e)
                                         (.stopPropagation e)
                                         (if (accepts-drop?)
                                           (do (set! (.. e -dataTransfer -dropEffect) "move")
                                               (flow/dispatch :items.dnd.navitem.state/on-drag-over-item
                                                              {:item item :pos (pointer-fraction e (.-current el-ref)) :direction direction
                                                               :context context :can-accept-drop-f can-accept-drop-f}
                                                              :quiet))
                                           (set! (.. e -dataTransfer -dropEffect) "none"))))
                       :on-drag-leave (fn [_] (when (drag-state) (flow/dispatch :items.dnd.navitem.state/on-drag-leave-item :quiet)))
                       :on-drop (fn [^js e]
                                  (when-let [state (drag-state)]
                                    (.preventDefault e)
                                    (.stopPropagation e)
                                    (if on-drop
                                      (on-drop state)
                                      (flow/dispatch :items.dnd.navitem.state/on-drop-default))
                                    (flow/dispatch :items.dnd.state/drag-end)))))
        inner (cond-> {:class (css :position :relative)
                       :on-mouse-enter #(when (and track-hover? (not (drag-state)) (not (.-current touching)))
                                          (flow/dispatch-sync :items.dnd.navitem.state/set-hover-item-id item-id :quiet))
                       :on-mouse-leave #(when (and track-hover? (not (drag-state)))
                                          (flow/dispatch-sync :items.dnd.navitem.state/set-hover-item-id nil :quiet))
                       :on-mouse-up #(set! (.-current touching) false)
                       :on-touch-start #(set! (.-current touching) true)}
                draggable?
                (assoc :draggable true
                       :on-drag-start (fn [^js e]
                                        (let [ids (when get-multi-item-ids (get-multi-item-ids))
                                              opts {:dragged-item-context context :can-drop-on-context-only? context-only?}
                                              source (.-currentTarget e)
                                              label #(display-label (flow/sub @flow/app-db :items.state/item %))]
                                          (if (seq ids)
                                            (do (set-drag-image! e source (map label ids))
                                                (flow/dispatch :items.dnd.navitem.state/on-drag-start-items ids pane-id opts))
                                            (do (set-drag-image! e source [(display-label item)])
                                                (flow/dispatch :items.dnd.navitem.state/on-drag-start-item item pane-id opts)))))
                       :on-drag-end (fn [_]
                                      (flow/dispatch :items.dnd.state/drag-end)
                                      (when track-hover?
                                        (flow/dispatch :items.dnd.navitem.state/set-hover-item-id nil)))))]
    [:div (merge {:class (cx (css :position :relative :padding-block "1px") class) :style style} outer)
     (into [:div inner] children)
     (when (and could-accept-drop? (flow/<sub :items.dnd.navitem.state/drop-context? context))
       [indicator item-id])]))

(defn dnd-item [props & children] [:f> dnd-item* props children])

(defn- row-wrapper
  "Rows with an item take part in drag and drop; plain rows just get padding."
  [{:keys [class item style] :as props} & children]
  (if (some? item)
    (into [dnd-item props] children)
    (into [:div {:class (cx (css :padding-block "3px") class) :style style}] children)))

(defn- hover-link [props & children]
  [hoverable props (into [link (apply dissoc props [:hover- :focused- :pressed- :hover-class :hover-style])] children)])

;; ---------------------------------------------------------------------------
;; Expand/collapse toggle (original jTe)

(defn expander [{:keys [top-level? empty? expanded? active? on-click]}]
  [:div {:data-wc :navbar-expand-collapse
         :class (css :display :flex :flex-shrink 0 :align-items :center :justify-content :center :padding-left "4px" :width "28px")}
   [button/expand-button {:class (if (and top-level? active?) (css :color (v :fg-base-elevated)) (css :color (v :fg-subtler-elevated)))
                          :disabled? empty? :empty? empty? :expanded? expanded? :on-click on-click}]])

;; ---------------------------------------------------------------------------
;; Section header (original wUe)

(defn- top-level-class
  "Top-level headers use the small-caps heading style (original oUe)."
  [top-level? active?]
  (cx (when top-level?
        (css :text-transform :uppercase :letter-spacing "1.04px" :font-family "Dinsical,system-ui,sans-serif"
             :font-size "13px" :font-weight 700 :line-height 1 "us-db9f0e74"))
      (if active? (css :color (v :fg-base-elevated)) (css :color (v :fg-subtle-elevated)))))

(defn section-header
  [{:keys [top-level? expandable? tooltip active? section-id empty? editor? on-context-menu route icon section-key
           title on-click style action]
    :or {top-level? true expandable? true}}]
  (r/with-let [hover (r/atom false)]
    (let [expanded? (flow/<sub :workspace.state.section/section-expanded? (or section-key section-id))
          active? (if (some? active?)
                    active?
                    (or (flow/<sub :items.state.select/selected-item-id? section-id)
                        (= route (flow/<sub :red.router/current-route))))
          show-action? (and editor? @hover)]
      [hoverable {:hover- hover}
       [:div {:class (css :display :flex :position :relative)}
        [common.tooltip/tooltip {:tooltip tooltip :alignment :top-align-left :distance 10 :delay 500}
         [link {:route route :on-click on-click :on-context-menu on-context-menu
                :class (cx (css :display :flex :border-radius "4px" :height "32px" :align-items :center :position :relative :flex 1)
                           (when show-action? (css :padding-right "34px"))
                           (css :cursor :pointer :overflow :hidden)
                           (cond active? (css :background-color (v :bg-navbar-selected))
                                 @hover (css :background-color (v :bg-navbar-hover)))
                           (top-level-class top-level? active?))
                :style style}
          [expander {:expanded? expanded? :active? active? :empty? (or empty? (not expandable?)) :top-level? top-level?
                     :on-click (fn [e]
                                 (.stopPropagation e) (.preventDefault e)
                                 (flow/dispatch :workspace.state.section/set-section-expanded (or section-key section-id) (not expanded?)))}]
          (when icon [:div {:class (css :padding "2px" :margin-right "8px")} icon])
          [masked-text {:mask-left 0 :mask-right 10 :class (css :flex 1)} title]]]
        (when show-action? action)]])))

;; ---------------------------------------------------------------------------
;; "Create new in …" button shown on hover (original EJe)

(defn create-child-button [{:keys [class data-wc tooltip shortcut on-click style]}]
  [common.tooltip/tooltip {:tooltip tooltip :shortcut shortcut :alignment :right :distance 14}
   [:div {:class (cx (css :position :absolute :top "7px" :right "7px" :width "18px" :height "18px" :display :flex
                          :align-items :center :justify-content :center :background-color (v :bg-navbar-selected) "us-3fae25e1")
                     [(css "@media (hover:hover) &:hover" {:background-color (v :bg-navbar-child-hover)})]
                     (css :border-radius "3px" :cursor :pointer :flex-shrink 0 :z-index 1)
                     [(css "&:active" {:box-shadow :none})]
                     class)
          :style style :data-wc data-wc
          :on-click (fn [e] (.stopPropagation e) (when on-click (on-click)))}
    [icon {:icon :add-12 :width 12 :height 12 :class (css :color (v :fg-subtle-elevated))}]]])

(defn- create-in-item [item scrollbar-visible?]
  (when (flow/<sub :workspace.state.get/editor?)
    [create-child-button {:data-wc "create-new-child"
                          :tooltip (str "Create new in " (model/item-label item))
                          :scrollbar-visible? scrollbar-visible?
                          :on-click #(flow/dispatch :items.new.state/show-new-item-modal {:context :navbar-item-title :location item})}]))

;; ---------------------------------------------------------------------------
;; Item rows (original LTe and item-content*)

(defmulti item-content* "The icon and title of an item row, by item type." (comp :item-type :item))

(defn- item-title
  "Original: qTe (pTe)."
  [item]
  [:div {:class (css :flex 1 :line-height 1 :padding-top "8px" :padding-right "6px" :padding-bottom "8px"
                     :color (v :fg-base-elevated) :overflow :hidden :white-space :nowrap :text-overflow :ellipsis)
         :style {:color (title-color item (elevated/elevated?))}}
   (display-label item)])

(defn- rename-input
  "Renames the item as it is typed; blur, Enter or Escape end it, and an
  emptied name goes back to the original. Original: mTe."
  [item]
  (r/with-let [original (model/item-label item)
               placeholder (display-label item)
               ref (fn [el] (when el (.focus el) (if (.-select el) (.select el) (js/setTimeout #(js/document.execCommand "selectAll")))))]
    [:input {:placeholder placeholder
             :ref ref
             :on-blur (fn []
                        (when (empty? (model/item-label @(flow/subscribe :items.state/item (:item-id item))))
                          (flow/dispatch-sync :items.state.rename/rename-item (:item-id item) original :quiet))
                        (flow/dispatch :items.state.rename/finish-rename-item))
             :type :text
             :class (cx (css :appearance :none :background-color "#0000" :background-image :none :outline-style :none
                             "us-ce76ce58")
                        (css :font-size :inherit :font-weight 500 :height "24px" :margin-block "5px" :border-style :none
                             :color (v :fg-base-elevated) :outline-style :none :flex-grow 1)
                        [(css "&::placeholder" {:opacity 1})
                         (css "&::placeholder" {:color (v :fg-input-placeholder-elevated)})])
             :spell-check false
             :default-value original
             :on-change (fn [e] (flow/dispatch-sync :items.state.rename/rename-item (:item-id item) (.. e -target -value) :quiet))
             :on-key-down (fn [^js e]
                            (.stopPropagation e)
                            (when (and (not (.-isComposing e)) (#{"Escape" "Enter"} (.-key e)))
                              (.blur (.-target e))))}]))

;; Team home files show "Home" (main.js:512448); the local library has no
;; team homes, so files use the default.
(defmethod item-content* :default [{:keys [item rename-context]}]
  [:<>
   [meta/item-icon item {:class (css :display :flex :flex-shrink 0 :margin-right "8px")}]
   (if (flow/<sub :items.state.rename/renaming-item? (:item-id item) rename-context)
     [rename-input item]
     [:f> item-title item])])

(defn- item-content [props] (item-content* props))

(defmulti selected-navbar-item? (fn [_pane-id item] (:item-type item)))
(defmethod selected-navbar-item? :default [_ item]
  @(flow/subscribe :items.state.select/selected-item-id? (:item-id item)))

(defmulti item-children "Nested rows under an expanded item, by item type." (fn [item _opts] (:item-type item)))

(declare child-rows)

(defmethod item-children :default [item opts]
  (when (flow/<sub :navbar.state/item-expanded? item)
    (let [ids (flow/<sub :items.state.tree/ordered-child-ids-with-limit (:item-id item) 50)]
      (when (seq ids)
        [:div {:class (css :display :flex :flex-direction :column :margin-left "16px")}
         [child-rows (:item-id item) opts]]))))

(defn- no-children?
  "Loaded with no children in the tree. Original: :items.state.tree.sync/no-children? (Psc)."
  [item-id]
  (and (flow/<sub :items.state/children-loaded? item-id)
       (zero? (flow/<sub :items.state.tree/child-ids-count item-id))))

(defn- item-expander
  "Original: ITe (empty unless expandable?, $kn)."
  [item]
  (let [expanded? (flow/<sub :navbar.state/item-expanded? item)]
    [expander {:expanded? expanded? :empty? (or (not (tree/can-parent? item)) (no-children? (:item-id item)))
               :on-click (fn [e]
                           (flow/dispatch :navbar.state/set-item-expanded item (not expanded?))
                           (.preventDefault e) (.stopPropagation e))}]))

(defn- rename-outline
  "The focus ring around a row being renamed. Original: vTe."
  []
  [:div {:class (css :position :absolute :top 0 :left 0 :width "100%" :height "32px" :z-index 1
                     :border-color (v :border-focus) :border-width "2px" :border-style :solid :border-radius "4px"
                     :pointer-events :none)}])

(defn- item-row* [{:keys [could-accept-drop? selected? in-favorites? dnd-context rename-context scrollbar-visible? item
                          on-drop draggable? can-accept-drop-f policy on-click dnd-context-only? route]}]
  (let [menu-uuid (react/use-memo random-uuid #js [])
        [hovered? _] (react/use-state false)
        hover (react/use-memo #(r/atom false) #js [])
        pane-id (flow/<sub :app.pane.layout.state/active-pane-id)
        item-id (:item-id item)
        route (or route (flow/<sub :items.url/labeled-route item))
        selected? (if (some? selected?) selected? (selected-navbar-item? pane-id item))
        highlighted? (or (and (flow/<sub :items.dnd.navitem.state/hover-item-id? item-id) @hover)
                         (and selected? platform/touch?))
        writable? (= :readwrite (:access item))
        draggable? (if (some? draggable?) draggable? (and writable? (tree/orderable-tree-item? item)))
        could-accept-drop? (if (some? could-accept-drop?) could-accept-drop? (some? item))
        can-parent? (tree/can-parent? item)
        rename-context (or rename-context (if in-favorites? :navbar-favorites :navbar-section))
        renaming? (flow/<sub :items.state.rename/renaming-item? item-id rename-context)
        menu-or-hover? (or highlighted? (flow/<sub :app.context-menu.state/menu-open? :uuid menu-uuid))
        show-create? (and writable? (or highlighted? hovered?) (not (flow/<sub :items.trash.state/item-or-parent-removed? item-id))
                          can-parent? (not renaming?) (not platform/mobile?))]
    [hoverable {:hover- hover}
     [:div {:class (css :display :flex :flex-direction :column :position :relative :user-select :none)}
      [dnd-item {:item item :on-drop on-drop :draggable? draggable? :can-accept-drop-f can-accept-drop-f
                 :class (css :display :flex :flex-direction :column) :track-hover? true
                 :context (or dnd-context :navbar) :context-only? dnd-context-only? :could-accept-drop? could-accept-drop?}
       [link {:class (cx (css :display :flex :align-items :center :height "32px" :transition :background-color
                              :transition-duration ".1s" :border-radius "4px" :position :relative :cursor :pointer :overflow :hidden)
                         (cond (and (not renaming?) selected?) (css :background-color (v :bg-navbar-selected))
                               menu-or-hover? (css :background-color (v :bg-navbar-hover)))
                         (when-not can-parent? (css :margin-left "18px" :padding-left "10px"))
                         (if show-create? (css :padding-right "24px") (css :padding-right "4px")))
              :data-wc "item"
              :draggable draggable?
              :route route
              :on-click on-click
              :on-context-menu (fn [e]
                                 (let [menu-id [:navbar (:item-type item)]]
                                   (when (contains? (methods app.context-menu.views/context-menu*) menu-id)
                                     (app.context-menu.views/show! e menu-id {:item-id item-id :uuid menu-uuid
                                                                             :in-favorites? in-favorites?
                                                                             :rename-context rename-context}))))}
        (when can-parent? [item-expander item])
        [item-content {:item item :rename-context rename-context :selected? selected?}]]
       (when show-create? [create-in-item item scrollbar-visible?])
       (when renaming? [rename-outline])]
      (when can-parent? [item-children item {:policy policy :scrollbar-visible? scrollbar-visible? :rename-context rename-context}])]]))

(defn item-row [props] [:f> item-row* props])

(defn- more-row
  "+N More, linking to the parent when it isn't open (original NTe)."
  [parent-id more]
  (let [selected? (flow/<sub :items.state.select/selected-item-id? parent-id)]
    [(if selected? :div link)
     {:class (cx (css :display :flex :align-items :center :transition :background-color :transition-duration ".1s"
                      :border-radius "4px" :position :relative :height "32px")
                 (when-not selected? (cx (css :cursor :pointer) [(css "&:hover" {:background-color (v :bg-navbar-hover)})]))
                 (css :overflow :hidden :z-index 1 :color (v :fg-subtler-elevated) :padding-inline "10px" :line-height 1 :margin-left "18px"))
      :route (when-not selected? (flow/<sub :items.url/best-route parent-id))}
     (str "+" more " More" (if selected? " →" "…"))]))

(defn- child-row [parent-id child-id opts]
  (when-let [item (flow/<sub :items.state/item parent-id child-id)]
    [item-row (update (assoc opts :item item) :policy merge (get-in item [:data :policy]))]))

(defn child-rows
  "Up to 50 ordered children of `parent-id`, then a +N More row (original $Te)."
  [parent-id {:keys [hidden-child-ids] :as opts}]
  (let [hidden (set hidden-child-ids)
        ids (remove hidden (flow/<sub :items.state.tree/ordered-child-ids-with-limit parent-id 50))
        more (- (flow/<sub :items.state.tree/child-ids-count parent-id) (count hidden) (count ids))]
    [:<>
     (for [id ids] ^{:key id} [child-row parent-id id (dissoc opts :hidden-child-ids)])
     (when (pos? more) [more-row parent-id more])]))

;; ---------------------------------------------------------------------------
;; Link rows such as Trash (original CSe)

(defn link-row [{:keys [selected? href folder on-drop route icon can-accept-drop-f title on-click highlight* icon* action]}]
  (r/with-let [hover (r/atom false)]
    (let [show-action? (and action @hover)
          route (or route (when folder (flow/<sub :items.url/labeled-route folder)))
          selected? (or selected?
                        (if folder
                          (= (:item-id folder) (flow/<sub :items.state.select/item-id))
                          (= route (flow/<sub :red.router/current-route))))]
      [row-wrapper {:item folder :on-drop on-drop :draggable? false :can-accept-drop-f can-accept-drop-f
                    :highlight* highlight* :class (css :padding-block 0) :track-hover? true :context :navbar
                    :could-accept-drop? true}
       [hover-link {:hover- hover
                    :class (cx (css :color (v :fg-base-elevated) :border-radius "4px" :height "32px" :padding-inline "6px" :display :flex
                                    :align-items :center :position :relative :text-decoration-line :none)
                               (if selected?
                                 (cx (css :background-color (v :bg-navbar-selected)) [(css "&:hover" {:background-color (v :bg-navbar-selected)})])
                                 [(css "&:hover" {:background-color (v :bg-navbar-hover)})]))
                    :on-context-menu (fn [e]
                                       (app.context-menu.views/show! e [:navbar :folder-like]
                                                                     {:item-id (:item-id folder) :route route}))
                    :route route :href href :on-click on-click}
        (or icon* (when icon [common.icon/icon {:icon icon :width 20 :height 20
                                                :class (cx (css :color (v :fg-subtler))
                                                           (css :margin-right "7px" :flex-shrink 0 :color (v :fg-subtle-elevated)))}]))
        [:div {:class (css :user-select :none :line-height 1 :white-space :nowrap :text-overflow :ellipsis :overflow :hidden :width "100%")}
         title]
        (when show-action? action)]])))
