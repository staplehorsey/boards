(ns desktop.tabs.views
  "The desktop app's tab bar: a tab per place, the + button, a tab's menu
  (Copy link, Duplicate tab, Pin tab, Close tab, Close other tabs), middle
  click to close, and dragging to reorder. Original: desktop.tabs.views (the
  tab bar rmg, tab nmg, add button omg and the tab menu; main.js:299990-300190,
  486560).

  The original drew the bar in its frameless window's title bar; here it is a
  strip above the app (the window keeps its system frame), and the app's
  page moves down to make room."
  (:require [app.context-menu.views :as context-menu]
            [app.snackbar.state]
            [common.menu :refer [menu-item menu-separator]]
            [desktop.tabs.state :as state]
            [items.model]
            [items.state]
            [items.state.select]
            [red.router]
            [reagent.dom.client :as rdc]
            [uni.flow :as flow :refer [<sub]]))

(def height 36)

(defn- tab-title [tab-id]
  (let [item-id (<sub ::state/tab-item-id tab-id)
        item (when item-id (<sub :items.state/item item-id))]
    (or (not-empty (str (or (get-in item [:data :title]) (get-in item [:data :name]))))
        (when item (items.model/item-type-name item))
        "My boards")))

(defn- copy-link! [path]
  (some-> js/navigator .-clipboard (.writeText (str js/location.origin path)))
  (flow/dispatch :app.snackbar.state/show-snackbar
                 {:title "Link copied" :icon :check-square-outline-20 :icon-color "oklch(73% 0.108778 184)"}))

(defmethod context-menu/context-menu* ::tab [{:keys [props]}]
  (let [{:keys [id path pinned?]} (:tab props)]
    [:<>
     [menu-item {:title "Copy link" :icon :link-20 :on-click #(copy-link! path)}]
     [menu-separator]
     [menu-item {:title "Duplicate tab" :icon :copy-20 :disabled? (not (<sub ::state/can-create-tab?))
                 :container-props {:data-wc "duplicate-tab"}
                 :on-click #(flow/dispatch ::state/duplicate-tab id)}]
     [menu-item {:title (if pinned? "Unpin tab" "Pin tab") :icon :lock-outline-20
                 :container-props {:data-wc "pin-tab"}
                 :on-click #(flow/dispatch ::state/toggle-tab-pinned id)}]
     [menu-separator]
     [menu-item {:title "Close tab" :icon :close-20 :disabled? (not (<sub ::state/can-close-tab? id))
                 :container-props {:data-wc "close-tab"}
                 :on-click #(flow/dispatch ::state/close-tab id)}]
     [menu-item {:title "Close other tabs" :icon :close-20 :disabled? (not (<sub ::state/can-close-other-tabs? id))
                 :container-props {:data-wc "close-other-tabs"}
                 :on-click #(flow/dispatch ::state/close-other-tabs id)}]]))

(defn- tab-rects []
  (vec (for [^js el (array-seq (js/document.querySelectorAll "[data-desktop-tab]"))
             :let [r (.getBoundingClientRect el)]]
         {:x (.-left r) :width (.-width r)})))

(defn- start-pointer-drag!
  "Drags tab `id` once the pointer moved 4px (original hmg); a plain click
  just shows it."
  [^js e id]
  (let [x0 (.-clientX e)
        dragging? (volatile! false)
        rects (tab-rects)]
    (letfn [(move [^js m]
              (let [dx (- (.-clientX m) x0)]
                (when (and (not @dragging?) (> (js/Math.abs dx) 4))
                  (vreset! dragging? true)
                  (flow/dispatch-sync ::state/start-drag id rects))
                (when @dragging? (flow/dispatch-sync ::state/move-tab dx id))))
            (up [_]
              (js/removeEventListener "pointermove" move)
              (js/removeEventListener "pointerup" up)
              (when @dragging?
                (flow/dispatch-sync ::state/drop-tab id)
                (js/setTimeout #(flow/dispatch ::state/move-tab-finish id) 120)))]
      (js/addEventListener "pointermove" move)
      (js/addEventListener "pointerup" up))))

(defn- tab [{:keys [id pinned?] :as t}]
  (let [active? (<sub ::state/active-tab? id)
        multiple? (<sub ::state/multiple-tabs?)
        offset (<sub ::state/drag-offset-at id)
        dragged? (<sub ::state/dragged-tab? id)
        any-drag? (<sub ::state/any-drag?)
        title (tab-title id)]
    [:div {:data-desktop-tab (str id) :data-wc "desktop-tab" :role "tab" :aria-selected active? :title title
           :style {:display "flex" :align-items "center" :gap "6px" :box-sizing "border-box" :height (- height 8)
                   :padding (if pinned? "0 10px" "0 6px 0 12px") :border-radius "6px" :cursor "default"
                   :flex (if pinned? "none" "0 1 200px") :min-width (if pinned? 0 72) :user-select "none"
                   :background (if active? "#2c3540" "transparent") :color (if active? "#f4f6f8" "#a9b3be")
                   :font "13px/1 Dinsical,system-ui,sans-serif" :position "relative"
                   :z-index (when dragged? 1)
                   :transform (when offset (str "translateX(" offset "px)"))
                   :transition (when (and any-drag? (not dragged?)) "transform .12s")}
           :on-pointer-down (fn [^js e]
                              (when (and (zero? (.-button e)) (not (.-ctrlKey e)) (not (.-altKey e)))
                                (flow/dispatch-sync ::state/set-active-tab-id id)
                                (start-pointer-drag! e id)))
           :on-aux-click (fn [^js e] (when (and (= 1 (.-button e)) multiple?) (flow/dispatch ::state/close-tab id)))
           :on-context-menu #(context-menu/show! % ::tab {:tab t})}
     ;; A pinned tab is narrow: the title's first letter (the original showed the item's icon).
     (when pinned? [:span {:aria-hidden true :style {:font-weight 600}} (subs title 0 1)])
     [:span {:style {:flex 1 :min-width 0 :overflow "hidden" :text-overflow "ellipsis" :white-space "nowrap"
                     :display (when pinned? "none")}}
      title]
     (when (and multiple? (not pinned?))
       [:button {:type "button" :aria-label "Close tab" :data-wc "desktop-tab-close"
                 :on-pointer-down #(.stopPropagation %)
                 :on-click (fn [^js e] (.stopPropagation e) (flow/dispatch ::state/close-tab id))
                 :style {:border 0 :background "transparent" :color "inherit" :cursor "pointer" :border-radius "4px"
                         :width 20 :height 20 :padding 0 :font-size "15px" :line-height "20px" :opacity 0.7}}
        "×"])]))

(defn- tab-bar []
  (let [tabs (<sub ::state/tabs)
        can-create? (<sub ::state/can-create-tab?)]
    [:div {:role "tablist" :data-wc "desktop-tab-bar"
           :style {:position "fixed" :top 0 :left 0 :right 0 :height height :z-index 9000 :box-sizing "border-box"
                   :display "flex" :align-items "center" :gap "2px" :padding "0 6px" :overflow "hidden"
                   :background "#1b2129" :border-bottom "1px solid #11161c"}}
     (for [t tabs] ^{:key (str (:id t))} [tab t])
     [:button {:type "button" :aria-label "New tab" :title "New tab" :data-wc "desktop-new-tab" :disabled (not can-create?)
               :on-click #(flow/dispatch ::state/new-tab)
               :style {:border 0 :background "transparent" :color "#a9b3be" :cursor "pointer" :border-radius "6px"
                       :width 28 :height 28 :font-size "18px" :flex "none"}}
      "+"]]))

(defn- watch-navigation!
  "The app going somewhere moves the active tab there (and into its history)."
  []
  (add-watch flow/app-db ::navigation
             (fn [_ _ old new]
               (when (or (not= (:items.state.select/selected-item-id old) (:items.state.select/selected-item-id new))
                         (not= (:red.router/current-route old) (:red.router/current-route new)))
                 (let [path (state/current-path new)]
                   (when (not= path (:path (state/active-tab new)))
                     (flow/dispatch ::state/on-navigate path true)))))))

(defonce ^:private root (atom nil))

(defn install!
  "Shows the tab bar and moves the app below it."
  []
  (when-not @root
    (let [style (js/document.createElement "style")
          el (js/document.createElement "div")]
      (set! (.-textContent style)
            (str "html.boards-desktop-tabs, html.boards-desktop-tabs body { top: " height "px !important; height: calc(100% - " height "px) !important; }"))
      (.append js/document.head style)
      (.add (.-classList js/document.documentElement) "boards-desktop-tabs")
      (set! (.-id el) "boards-desktop-tabs")
      (.append js/document.documentElement el)
      (reset! root (rdc/create-root el))
      (flow/dispatch-sync ::state/init)
      (rdc/render @root [tab-bar])
      (watch-navigation!))))
