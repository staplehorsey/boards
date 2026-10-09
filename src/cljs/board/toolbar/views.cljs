(ns board.toolbar.views
  "The board toolbar on the left: the mode switcher, then the tools of the
  current mode (or of the active tool). Original: board.toolbar.views (mOg,
  iOg, toolbar-content*, toolbar-views*, main.js:309675-309730, 490246-490275)
  and the tool buttons it is built from (P2f, K2f, T5, FMg, d3f, O3,
  main.js:286145-286400, 479627-479800)."
  (:require [app.context-menu.state]
            [board.canvas.pointer.touch :as touch]
            [app.context-menu.views :as context-menu]
            [app.keyboard.state]
            [board.connector.state]
            [board.connector.state.add]
            [board.flowchart.tools.state]
            [board.comment.state]
            [board.frame.model]
            [board.frame.section.state]
            [board.frame.state]
            [board.contextbar.views.controls]
            [board.freehand.state]
            [board.freehand.views.color]
            [board.freehand.views.pens]
            [board.icon.state]
            [board.link.state]
            [board.mindmap.state]
            [board.movable.views.add]
            [board.object.render :as render]
            [board.plan.stack.canvas]
            [board.plan.task.canvas]
            [board.plan.stack.state]
            [board.plan.note.state]
            [board.sequence-diagram.state]
            [board.plan.task.state]
            [board.wireframe.element.state]
            [board.wireframe.frame.state]
            [board.wireframe.icon.state]
            [board.sidebar.templates.state]
            [workspace.settings.state]
            [board.simple-note.state]
            [board.template.state]
            [common.tourtip :as tourtip]
            [board.text.object.state]
            [board.tool.state :as tool]
            [board.toolbar.add-menu.s]
            [board.toolbar.mode.state :as mode]
            [board.toolbar.state :as toolbar]
            [board.toolbar.views.shared :as shared]
            [board.viewport.main.state]
            [board.viewport.pan.state]
            [common.button :as button]
            [common.elevated :refer [elevated]]
            [common.fancy-input :refer [fancy-input]]
            [common.icon :refer [icon]]
            [icon.views :as icon-views]
            [common.resize :as resize]
            [common.tooltip :refer [tooltip]]
            [geom.paper :as paper]
            [items.state.select]
            [red.content-size]
            [red.keyboard.views :as kb]
            [reagent.core :as r]
            [red.keyboard]
            [red.react]
            [red.color]
            [red.dom]
            [theme.model]
            [theme.model.token]
            [theme.state]
            [task.features]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]))

;; ---------------------------------------------------------------------------
;; Buttons

(defn- limit-tooltip
  "The tooltip of a tool the object limit disabled: what happened, and a way
  to upgrade. Original: N2f (with the Upgrade button Mue)."
  [distance]
  {:tooltip [:div {:class (css :display :flex :flex-direction :column :align-items :center :gap "8px"
                               :white-space :normal :width "200px" :text-align :center :padding "4px")}
             [:div "Free object limit reached. Upgrade to create unlimited board objects."]
             [button/styled-button {:variant :primary :size :s
                                    :on-click #(flow/dispatch :workspace.settings.state/open-settings :billing)}
              "Upgrade plan"]]
   :delay 0
   :interactive-content? true
   :alignment :right
   :distance distance})

(defn- tool-button
  "A toolbar button. Original: P2f."
  [{:keys [limit-reached? disabled? tooltip active? hide-tips? shortcut on-click style id class vk] icon-name :icon}]
  [common.tooltip/tooltip (if (and disabled? limit-reached?)
                            (limit-tooltip 16)
                            {:tooltip (when-not hide-tips? tooltip)
                             :shortcut (when-not hide-tips? shortcut)
                             :alignment :right
                             :distance 16})
   [:div {:id id
          :class (cx (if active? (css :color (v :fg-on-color)) (css :color (v :fg-base-elevated)))
                     (css :width "32px" :height "32px" "us-a5cd1dfa us-1dfa5a25")
                     (if disabled? (css :cursor :default) (css :cursor :pointer))
                     (when disabled? (css :opacity ".5"))
                     (css :position :relative :border-radius "6px" :box-sizing :border-box :flex-shrink 0 :display :flex
                          :align-items :center :justify-content :center :margin-bottom "2px"
                          :-webkit-tap-highlight-color :transparent)
                     (if active?
                       (css :border-color (v :border-subtle-elevated) :border-width "1px" :border-style :solid)
                       (css :border-color "#0000" :border-width "1px" :border-style :solid))
                     (when (and (not active?) (not disabled?))
                       [(css "&:hover" {:background-color (v :bg-toolbar-hover)})])
                     (when-not disabled?
                       [(css "&:hover" {:border-color (v :border-subtle-elevated) :border-width "1px" :border-style :solid})])
                     class)
          :style (merge (when active? {:background-color (toolbar/active-tool-color (<sub ::mode/toolbar-mode-for vk))})
                        style)
          :on-click (when-not disabled? on-click)}
    [icon {:icon icon-name}]]])

(defn- divider
  "Original: K2f."
  [{:keys [class style]}]
  [:div {:class (cx (css :background-color (v :bg-subtle-elevated) :width "32px" :height "1px" :flex-shrink 0
                         :margin-inline :auto)
                    class)
         :style style}])

(defn- pri-tool-button
  "A button selecting a primary tool. Original: T5."
  [vk tool-key & {:keys [id class style hide-tips? on-click]}]
  (let [t (tool/pri-tool tool-key)
        active? (<sub ::tool/active-pri-tool? t)
        limit-reached? (<sub :workspace.state.get/object-limit-reached?)
        disabled? (or (:disabled? t) (and limit-reached? (not (:always-available? t))))]
    [tool-button {:active? active?
                  :hide-tips? hide-tips?
                  :icon (:icon t)
                  :shortcut (:shortcut t)
                  :on-click (if active? #(flow/dispatch ::tool/unselect-tool) on-click)
                  :style style
                  :id id
                  :class class
                  :limit-reached? limit-reached?
                  :disabled? disabled?
                  :tooltip (or (when disabled? (:disabled-tooltip t)) (:tooltip t))
                  :vk vk}]))

(defn- spotlight-button
  "A larger tool button that can also be dragged onto the board. Original: FMg."
  [{:keys [id class style tool hide-tips? on-click tooltip shortcut vk]} & children]
  (let [active? (<sub ::tool/active-pri-tool? tool)
        limit-reached? (<sub :workspace.state.get/object-limit-reached?)
        disabled? (boolean (or (:disabled? tool) limit-reached?))
        label (or (when disabled? (:disabled-tooltip tool)) tooltip (:tooltip tool))]
    [common.tooltip/tooltip (if (and disabled? limit-reached?)
                              (limit-tooltip 16)
                              {:tooltip (when-not hide-tips? label)
                               :shortcut (when (and (not hide-tips?) (not disabled?))
                                           (or shortcut (:shortcut tool)))
                               :alignment :right
                               :distance 16})
     (into [:div {:id id
                  :aria-label (or label (:tooltip tool))
                  :class (cx (if active? (css :color (v :fg-on-color)) (css :color (v :fg-base-elevated)))
                             (css :width "32px" :height "32px" :position :relative :border-radius "6px"
                                  :box-sizing :border-box :border-color "#0000" :border-width "1px" :border-style :solid
                                  :display :flex :align-items :center :justify-content :center :margin-bottom "4px"
                                  :overflow :hidden "us-a5cd1dfa us-1dfa5a25")
                             (when active? (css :border-color (v :border-subtle-elevated) :border-width "1px" :border-style :solid))
                             (when-not active? [(css "&:hover" {:background-color (v :bg-toolbar-hover)})])
                             [(css "&:hover" {:border-color (v :border-subtle-elevated) :border-width "1px" :border-style :solid})]
                             (if disabled? (css :cursor :default) (css :cursor :pointer))
                             (when disabled? (css :opacity ".5"))
                             class)
                  :style (merge style (when active? {:background-color (toolbar/active-tool-color (<sub ::mode/toolbar-mode-for vk))}))
                  :on-click (when-not disabled?
                              (fn []
                                (if active?
                                  (flow/dispatch ::tool/unselect-tool)
                                  (when on-click (on-click)))))}]
           children)]))

(defn- split-hiccup [el]
  (let [[tag attrs & more] el]
    (if (map? attrs) [tag attrs more] [tag {} (cons attrs more)])))

(defn- draggable-tool
  "The icon of a spotlight button: press to pick the tool, or drag it onto
  the board, where it is added at the drop. While dragging the icon follows
  the pointer over the toolbar, and a second copy fades in in its place.
  A touch drags it the same way, as the mouse events it is converted to
  (b3f, c3f, $2f). Original: d3f/e3f."
  [{:keys [on-select-tool tool-key disabled?]} child]
  (r/with-let [pressed? (r/atom false)
               dragging? (atom false)
               el (atom nil)
               start (atom nil)
               offset (r/atom {:x 0 :y 0})
               left (r/atom :auto)
               pointer (r/atom nil)
               listeners (atom nil)
               remove-listeners! #(doseq [[t h] @listeners] (.removeEventListener js/window t h))
               drop! (fn [^js e]
                       (let [moved (let [s @start] (js/Math.hypot (- (.-pageX e) (:x s)) (- (.-pageY e) (:y s))))
                             on-toolbar? (flow/sub @flow/app-db ::toolbar/cursor-on-toolbar?)
                             vk (flow/sub @flow/app-db :board.viewport.main.state/selected-file-viewport-key)]
                         (remove-listeners!)
                         (reset! pressed? false)
                         (reset! dragging? false)
                         (flow/dispatch ::toolbar/set-tool-dragging? tool-key false)
                         (cond
                           (and on-toolbar? (> moved 6)) (flow/dispatch ::tool/unset-pri-tool)
                           (not on-toolbar?) (flow/dispatch :board.movable.views.add/add-finish vk))))
               start-drag! (fn []
                             (reset! dragging? true)
                             (reset! listeners {"mouseup" drop! "mousemove" #(reset! pointer {:x (.-clientX %) :y (.-clientY %)})
                                               "touchend" #(touch/->mouse! "mouseup" %)})
                             (doseq [[t h] @listeners] (.addEventListener js/window t h))
                             (flow/dispatch ::toolbar/set-tool-dragging? tool-key true)
                             (flow/dispatch-sync ::tool/unset-pri-tool)
                             (on-select-tool true))]
    (let [disabled? (or disabled? (<sub :workspace.state.get/object-limit-reached?))
          dragging (<sub ::toolbar/tool-dragging? tool-key)
          on-toolbar? (<sub ::toolbar/cursor-on-toolbar?)
          [tag props more] (split-hiccup child)
          press-handlers (when-not disabled?
                           {:on-mouse-down (fn [^js e]
                                             (.preventDefault e)
                                             (reset! pressed? true)
                                             (reset! offset {:x (.. e -nativeEvent -offsetX) :y (.. e -nativeEvent -offsetY)})
                                             (reset! start {:x (.-pageX e) :y (.-pageY e)})
                                             (reset! pointer {:x (.-clientX e) :y (.-clientY e)})
                                             (when (and @el (= :auto @left))
                                               (reset! left (- (.-x (.getBoundingClientRect @el))
                                                               (.-x (.getBoundingClientRect (.-parentElement @el)))))))
                            ;; The original resets React state here, so the toolbar re-renders
                            ;; (leaving the mode's toolbar) before the pointer moves on.
                            :on-mouse-up (fn []
                                           (when (and @pressed? (not @dragging?))
                                             (on-select-tool false)
                                             (reset! pressed? false))
                                           (r/flush))
                            :on-mouse-move (fn [^js e]
                                             (when (and @pressed? (not @dragging?)
                                                        (let [s @start] (> (js/Math.hypot (- (.-pageX e) (:x s)) (- (.-pageY e) (:y s))) 3)))
                                               (start-drag!)))
                            :on-mouse-leave (fn [] (when (and @pressed? (not @dragging?)) (start-drag!)))
                            :on-touch-start #(touch/->mouse! "mousedown" %)
                            :on-touch-move #(touch/->mouse! "mousemove" %)
                            :on-touch-end #(touch/->mouse! "mouseup" %)})
          ;; The copy waits off to the left while the pointer is on the toolbar.
          ;; Until the first render after the pointer arrives it still covers
          ;; the icon, so it takes the press as well.
          ghost (-> props
                    (update :class cx (css :transition "left .1s ease-in") (css :position :absolute)
                            (if dragging (css :opacity 1) (css :opacity 0)))
                    (update :style merge {:left (if on-toolbar? -60 @left)})
                    (merge press-handlers
                           ;; The copy slides away (to -60) as soon as the toolbar sees the pointer,
                           ;; which can be just after the press: the pointer then "leaves" it without
                           ;; moving, and that is no drag. Only a pointer that moved drags it. (The
                           ;; original's copy takes no press at all, d3f's wa.)
                           (when press-handlers
                             {:on-mouse-leave (fn [^js e]
                                                (when (and @pressed? (not @dragging?)
                                                           (let [s @start] (> (js/Math.hypot (- (.-pageX e) (:x s)) (- (.-pageY e) (:y s))) 3)))
                                                  (start-drag!)))})
                           {:on-click #(.stopPropagation %)}))
          handle (merge props
                        {:ref #(reset! el %)
                         :class (cx (:class props) (css :touch-action :none)
                                    (cond disabled? (css :cursor :default) @pressed? (css :cursor :grabbing) :else (css :cursor :grab))
                                    (when dragging (cx (css :position :fixed) (css :z-index 1) (css :pointer-events :none)))
                                    (when (and dragging (not on-toolbar?)) (css :display :none)))
                         :style (merge (:style props)
                                       (when dragging
                                         (let [p @pointer o @offset]
                                           {:top (- (:y p) (:y o)) :left (- (:x p) (:x o))})))
                         :on-click #(.stopPropagation %)}
                        press-handlers)]
      [:<>
       (into [tag ghost] more)
       (into [tag handle] more)])
    (finally (remove-listeners!))))

;; ---------------------------------------------------------------------------
;; Mode switcher

(def ^:private mode-colors
  {:flowchart (css :color "oklch(70% .1666 301)")
   :wireframe (css :color "oklch(68% .160387 280)")
   :tasks (css :color "oklch(70% .1129 184)")})

(def ^:private mode-icons {:flowchart :mode-diagram-16 :wireframe :mode-wireframe-16 :tasks :mode-cards-16})

(defn- mode-button
  "Original: QVg."
  [vk mode active?]
  [tooltip {:tooltip (str (mode/toolbar-mode-name mode) " mode")
            :shortcut (mode/toolbar-mode-shortcut mode)
            :alignment :right
            :distance 19}
   [button/button {:class (cx (css :height "26px" :background-clip :padding-box :display :flex :align-items :center
                                   :justify-content :center :border-radius "6px" "us-99275248")
                              (if active?
                                (cx (css :cursor :default :background-color (v :mode-active-bg)) (get mode-colors mode))
                                (cx (css :cursor :pointer :color (v :fg-toolbar-muted))
                                    [(css "&:hover" {:color (v :fg-base-elevated) :background-color (v :mode-hover-bg)})]
                                    [(css "&:active" {:color (v :fg-base-elevated)})])))
                   :on-click #(when-not active? (flow/dispatch ::mode/switch-mode-for vk mode))}
    [icon {:icon (mode-icons mode)}]]])

(defn- mode-switcher
  "Original: RVg."
  [{:keys [file-id] :as vk}]
  (let [current (<sub ::mode/toolbar-mode-for vk)]
    [:div {:class (css :width "44px" :align-self :center :padding-inline "4px" :padding-top "4px" :padding-bottom "5px"
                       :gap "1px" :background-color (v :mode-bg) :border-top-color (v :mode-border) :border-top-width "1px"
                       :border-top-style :solid :border-left-color (v :mode-border) :border-left-width "1px"
                       :border-left-style :solid :border-right-color (v :mode-border) :border-right-width "1px"
                       :border-right-style :solid :overflow :hidden :display :flex :flex-direction :column
                       :align-items :stretch :flex-shrink 0)}
     [mode-button vk :flowchart (= current :flowchart)]
     [mode-button vk :wireframe (= current :wireframe)]
     (when (<sub :task.features/tasks-in-boards? file-id)
       [mode-button vk :tasks (= current :tasks)])]))

;; ---------------------------------------------------------------------------
;; Scrolling column

(defn- scroll-area
  "Original: W2f."
  [{:keys [container-style contents measure! scroll-el- class style]}]
  ;; Wheel events scroll the toolbar and stop there instead of zooming the
  ;; board (the original's ZP listener with :passive true).
  (r/with-let [stop-wheel (fn [^js e] (.stopPropagation e))
               ref (fn [el]
                     (when-let [old @scroll-el-] (.removeEventListener old "wheel" stop-wheel))
                     (some-> el (.addEventListener "wheel" stop-wheel #js {:passive true}))
                     (reset! scroll-el- el))]
    [resize/observer {:on-resize measure!}
     [:div {:ref ref
            :on-scroll measure!
            :class (cx (css :scrollbar-width :none :-ms-overflow-style :none "&::-webkit-scrollbar" {:width 0 :display :none}
                            "us-a1de7c0e")
                       (css :overflow-x :hidden :overflow-y :auto))
            :style container-style}
      (into [:div {:class (cx (css :display :flex :flex-direction :column :align-items :center :padding-block "6px"
                                   :padding-inline "5px")
                              class)
                   :style style}]
            contents)]]))

(defn- scroll-fades
  "Original: T2f."
  [{:keys [scrolled-to-bottom?- scrolled-to-top?- show-top-fade?]}]
  (let [fade (cx (css :position :absolute :left 0 :right 0 :height "40px" :pointer-events :none
                      :transition-property :opacity :transition-duration ".15s"
                      :transition-timing-function "cubic-bezier(.4,0,.2,1)" "us-87fd4856 us-220a9ef5")
                 (css :transition-duration ".2s" :transition-timing-function :ease :border-radius "10px"
                      :background-image "linear-gradient(var(--bg-toolbar-fade), var(--bg-menu-elevated))"))]
    [:<>
     (when show-top-fade?
       [:div {:class (cx fade (css :top 0 :transform "rotate(180deg)")
                         (if @scrolled-to-top?- (css :opacity 0) (css :opacity 1)))
              :aria-hidden true}])
     [:div {:class (cx fade (css :bottom 0) (if @scrolled-to-bottom?- (css :opacity 0) (css :opacity 1)))
            :aria-hidden true}]]))

(defn- scroll-column
  "Original: O3."
  [{:keys [class style container-style show-top-fade?]} & children]
  (r/with-let [scroll-el- (atom nil)
               bottom?- (r/atom true)
               top?- (r/atom true)
               measure! (fn []
                          (let [el @scroll-el-]
                            (reset! bottom?- (if el (= 0 (js/Math.floor (- (.-scrollHeight el) (+ (.-scrollTop el) (.-offsetHeight el))))) true))
                            (reset! top?- (if el (= 0 (.-scrollTop el)) true))))]
    [:<>
     [scroll-area {:container-style container-style :contents children :measure! measure! :scroll-el- scroll-el-
                   :class class :style style}]
     [scroll-fades {:scrolled-to-bottom?- bottom?- :scrolled-to-top?- top?- :show-top-fade? show-top-fade?}]]))

;; ---------------------------------------------------------------------------
;; Tools

(defn- select-tool-button
  "Original: uZg."
  [vk]
  [tool-button {:icon :cursor-20
                :tooltip "Select"
                :shortcut "esc"
                :active? (<sub ::shared/selection-tool-active?)
                :on-click #(flow/dispatch ::shared/select-selection-tool)
                :class (css :margin-bottom "4px")
                :vk vk}])

(defn- pan-tool-button
  "Original: wZg."
  [vk]
  [tool-button {:icon :hand-20
                :tooltip "Pan"
                :shortcut "space"
                :active? (<sub ::shared/pan-tool-active?)
                :on-click #(flow/dispatch ::shared/select-pan-tool)
                :class (css :margin-bottom 0)
                :vk vk}])

(defn- select-and-pan
  "Original: xZg."
  [vk]
  [:<>
   [select-tool-button vk]
   [pan-tool-button vk]
   [divider {:class (css :margin-block "4px")}]])

(defn- spotlight-group
  "Original: g4m."
  [& children]
  [:div {:class (css :margin-bottom "4px")} (into [:<>] children) [divider {}]])

(defn- active-tool-key [] (:key (<sub ::tool/active-pri-tool)))

(defn- template-tip
  "The \"Find templates here\" tip by the template button, shown once the
  templates sidebar was closed by hand the first time; leaving it resets that
  flag. Original: RYg."
  []
  (r/with-let [_ nil]
    (when (<sub :board.sidebar.templates.state/show-tourtip?)
      [tourtip/tourtip {:title "Find templates here"
                        :text "Use the toolbar button to browse and add templates to your board."
                        :image "/s/images/template-browser-tooltip-2x_feaa05b9935b8e5f82fa1d4c793377a5.png"
                        :aspect-ratio "248 / 140"
                        :anchor-id "template-browser-tool"
                        :on-show #(flow/dispatch :board.sidebar.templates.state/set-tourtip-seen true)
                        :on-dismiss #(flow/dispatch :board.sidebar.templates.state/set-user-closed-sidebar-first-time false)}])
    (finally (flow/dispatch :board.sidebar.templates.state/set-user-closed-sidebar-first-time false))))

(defn- more-tools
  "Original: AZg (with DOg, wXg, JXg, zWg, oWg, TYg, VYg)."
  [vk {:keys [icon-tool]}]
  [:<>
   [pri-tool-button vk :connector :id "connector-toolbar-button" :hide-tips? (= :connector (active-tool-key))
    :on-click #(flow/dispatch :board.connector.state/select-connector-tool)]
   [pri-tool-button vk :text :on-click #(flow/dispatch :board.text.object.state/select-text-tool)]
   (or icon-tool
       [pri-tool-button vk :icon :hide-tips? (= :icon (active-tool-key))
        :on-click #(flow/dispatch :board.icon.state/select-icon-tool)])
   ;; Not hidden in a sandbox (the original's :file.state.sandbox/sandbox-edit?): there are no sandboxes here.
   [pri-tool-button vk :link :hide-tips? (= :link (active-tool-key))
    :on-click #(flow/dispatch :board.link.state/show-add-link)]
   [pri-tool-button vk :freehand :on-click #(flow/dispatch :board.freehand.state/select-freehand-tool)]
   [pri-tool-button vk :section :on-click #(flow/dispatch :board.frame.section.state/select-section-tool)]
   (when (<sub :board.template.state/show-pri-tool?)
     [:<>
      [template-tip]
      [pri-tool-button vk :add-template :id "template-browser-tool"
       :on-click #(flow/dispatch :board.template.state/open-template-dialog)]])
   [pri-tool-button vk :add-menu :on-click #(flow/dispatch :board.toolbar.add-menu.s/open-add-menu)]])

(defn- tools-column
  "Original: HZg."
  [vk {:keys [spotlight-tools icon-tool show-top-fade?]}]
  [:<>
   [mode-switcher vk]
   [scroll-column {:show-top-fade? show-top-fade? :class (css :padding-top "6px" :padding-bottom "4px")}
    [select-and-pan vk]
    ;; The comment tool shows while the plan's object limit is used up (VB), when no
    ;; more objects can be added but comments can. Original: HZg with T5 :comment.
    (when (<sub :workspace.state.get/object-limit-reached?)
      [pri-tool-button vk :comment :on-click #(flow/dispatch ::tool/select-pri-tool :comment)])
    (into [spotlight-group] spotlight-tools)
    [more-tools vk {:icon-tool icon-tool}]]])

(defn- icon-rect
  "The tool's icon rect scaled to `size`, centred. Original: NKg."
  [shape-type size]
  (let [c (* (/ size 24) 0.75)
        {:keys [width height]} (-> (:icon-rect (tool/pri-tool [:shape shape-type]))
                                   (update :width #(js/Math.floor (* c %)))
                                   (update :height #(js/Math.floor (* c %))))]
    {:x (/ (- size width) 2) :y (/ (- size height) 2) :width width :height height}))

;; Cloud and star outlines aren't ported (their points are random in the
;; original); their icons, and the bracket's (centred, jUe's :icon?), are the
;; original's drawings.
;; (The board draws them from random spikes, so the toolbar keeps these fixed copies; there is nothing faithful to render.)
(def ^:private fixed-icon-paths-24
  "The same at 24px (the bar's shape picker)."
  {:left-brace "M14,4c-1.1,0 -2,0.9 -2,2c0,1.1 0,2.9 0,4c0,1.1 -0.9,2 -2,2c-1.1,0 0,0 0,0c0,0 -1.1,0 0,0c1.1,0 2,0.9 2,2c0,1.1 0,2.9 0,4c0,1.1 0.9,2 2,2"
   :cloud "M16.62,7.38c1.52,-0.16 2.91,0.9 3.29,2.48c0.38,1.58 -0.38,3.23 -1.78,3.87c0.89,1.06 0.92,2.66 0.07,3.75c-0.85,1.09 -2.32,1.34 -3.45,0.59c-0.43,1.17 -1.47,1.94 -2.64,1.94c-1.17,0 -2.22,-0.77 -2.65,-1.93c-0.84,0.73 -2.06,0.67 -2.83,-0.15c-0.77,-0.82 -0.84,-2.13 -0.16,-3.03c-1.58,-0.44 -2.62,-2.06 -2.45,-3.8c0.17,-1.74 1.5,-3.09 3.13,-3.17c-0.48,-1.38 0.09,-2.93 1.31,-3.59c1.22,-0.67 2.72,-0.24 3.48,0.98c0.83,-0.65 1.93,-0.79 2.88,-0.37c0.95,0.42 1.63,1.35 1.79,2.45z"
   :star "M15.43,8.4l4.57,1.13l-3.67,2.85l1.83,3.44l-3.99,-0.5l-2.13,4.67l-2.72,-4.38l-4.03,0.48l1.34,-3.68l-2.65,-1.96l3.05,-1.31l-0.18,-4.14l4,1.56l3.8,-2.58l0.77,4.4z"})

(def ^:private fixed-icon-paths
  {:left-brace "M11.63,3.5c-0.9,0 -1.62,0.73 -1.62,1.63c0,0.9 0,2.35 0,3.25c0,0.9 -0.73,1.63 -1.62,1.63c-0.9,0 0,0 0,0c0,0 -0.9,0 0,0c0.9,0 1.63,0.73 1.63,1.63c0,0.9 0,2.35 0,3.25c0,0.9 0.73,1.63 1.63,1.63"
   :cloud "M13.49,6.43c1.28,-0.2 2.52,0.51 2.9,1.66c0.38,1.15 -0.23,2.38 -1.42,2.87c0.29,0.84 0.12,1.75 -0.45,2.45c-0.57,0.7 -1.47,1.1 -2.42,1.08c0.07,1.02 -0.75,1.9 -1.85,2c-1.1,0.09 -2.07,-0.64 -2.2,-1.66c-0.98,0.65 -2.32,0.57 -3.19,-0.2c-0.87,-0.77 -1.03,-2.01 -0.37,-2.95c-0.72,-0.61 -1.08,-1.5 -0.96,-2.4c0.12,-0.9 0.7,-1.68 1.56,-2.11c-0.26,-0.94 0.17,-1.92 1.06,-2.43c0.89,-0.51 2.03,-0.42 2.82,0.22c0.45,-1.15 1.81,-1.75 3.05,-1.35c1.24,0.4 1.91,1.65 1.49,2.81z"
   :star "M13.11,7.23l3.39,0.92l-2.58,2.54l1.51,3.25l-3.34,-0.45l-1.42,3.01l-1.9,-2.68l-3.78,0.87l1.32,-3.92l-2.81,-2.5l3.54,-0.95l-0.09,-3.4l2.67,1.81l2.85,-2.24l0.65,3.73z"})

(defn shape-icon
  "A shape outlined in `color`, to put in a `size` svg. Original: PKg (the
  shape rendered with :icon? :no-fill? and a 1.5 outline)."
  [{:keys [shape-type color size] :or {size 24}}]
  (let [shape {:data {:shape-type shape-type :rect (icon-rect shape-type size)}}
        d (or (get (if (= 24 size) fixed-icon-paths-24 fixed-icon-paths) shape-type)
              (paper/path-data (render/shape-path shape) 2))
        {:keys [top bottom left right] :or {top 0 bottom 0 left 0 right 0}} (render/content-padding shape)
        r2 #(/ (js/Math.round (* % 100)) 100)]
    [:g
     [:path {:d d :data-stroke (str "stroke-outline-no-fill/" color) :fill "none" :stroke-width 1.5 :stroke color}]
     [:g {:class "content"}
      [:g [:g [:g [:g [:text {:data-fill (str "text/" color) :fill "oklch(33% 0.03 248)"}
                       [:tspan {:font-family "Dinsical, system-ui, sans-serif" :font-style :normal :font-weight :normal
                                :x (r2 (+ (/ size 2) (/ (- left right) 2))) :y (r2 (+ (/ size 2) 5 (/ (- top bottom) 2)))}]]]]]]]]))

(defn- shapes-tool
  "Original: DZg."
  [vk]
  (let [user-selected (<sub :board.flowchart.tools.state/user-selected-shape-type)
        shape-type (<sub :board.flowchart.tools.state/selected-shape-type)
        t (tool/pri-tool [:shape shape-type])]
    ^{:key :shape}
    [spotlight-button {:tool t
                       :hide-tips? (<sub ::toolbar/tool-dragging? :shape)
                       :tooltip "Diagram shapes"
                       :shortcut "S"
                       :class (css :cursor :pointer)
                       :on-click #(flow/dispatch-sync :board.flowchart.tools.state/select-shape-tool nil :generic? true)
                       :vk vk}
     [draggable-tool {:tool-key :shape
                      :on-select-tool (fn [dragging?]
                                        (flow/dispatch-sync :board.flowchart.tools.state/select-shape-tool nil
                                                            :generic? true :dragging? dragging?))}
      (let [color (if (<sub :board.tool.state/active-pri-tool? t)
                    "var(--us-fg-on-color-31249f46)"
                    "var(--us-fg-base-elevated-88b39708)")]
        (cond
          (nil? user-selected) [icon {:icon :obj-shapes-20}]
          (:special? t) [icon {:icon (:icon t) :style {:color color}}]
          :else [:svg {:width 20 :height 20 :view-box "0 0 20 20"}
                 [shape-icon {:shape-type shape-type :color color :size 20}]]))]]))

(defn- sticky-note-tool
  "Original: iWg."
  [vk]
  [spotlight-button {:tool (tool/pri-tool :simple-note)
                     :hide-tips? (<sub ::toolbar/tool-dragging? :simple-note)
                     :vk vk}
   [draggable-tool {:tool-key :simple-note
                    :on-select-tool #(flow/dispatch-sync :board.simple-note.state/select-simple-note-tool :visible? false)}
    [icon {:icon :obj-sticky-20}]]])

(defn- mindmap-tool
  "Original: HMg."
  [vk]
  [spotlight-button {:tool (tool/pri-tool :mindmap)
                     :hide-tips? (<sub ::toolbar/tool-dragging? :mindmap)
                     :vk vk}
   [draggable-tool {:tool-key :mindmap
                    :on-select-tool #(flow/dispatch-sync :board.mindmap.state/select-mindmap-tool)}
    [icon {:icon :obj-mind-map-horz-curvy-20}]]])

;; ---------------------------------------------------------------------------
;; Toolbar content

(defmulti toolbar-content*
  "The toolbar's content for [:mode mode] or [:tool tool-type]. Original: toolbar-content* (S5)."
  (fn [_vk toolbar-mode active-tool] (toolbar/toolbar-key {:toolbar-mode toolbar-mode :active-tool active-tool})))

;; A tool without its own toolbar shows its mode's.
(defmethod toolbar-content* :default [vk toolbar-mode active-tool]
  (when active-tool (toolbar-content* vk toolbar-mode nil)))

;; The original's toolbars leave their keyboard mode from a passive effect
;; cleanup, after the children's layout cleanups (e.g. the template tip's).
(defn- leave-mode-later! [modes]
  (js/queueMicrotask #(flow/dispatch :app.keyboard.state/leave-mode modes)))

(defn- flowchart-toolbar
  "Original: JZg."
  [vk]
  (r/with-let [modes {:kb-mode/flowchart-tool {:viewport-key vk}}
               _ (flow/dispatch :app.keyboard.state/enter-mode modes)]
    [tools-column vk {:spotlight-tools [[shapes-tool vk] [sticky-note-tool vk] [mindmap-tool vk]]
                      :show-top-fade? true}]
    (finally (leave-mode-later! modes))))

(defmethod toolbar-content* [:mode :flowchart] [vk _ _] [flowchart-toolbar vk])

(defn- wireframe-toolbar
  "Original: Vki (with bii, Hki, Tki)."
  [vk]
  (r/with-let [modes {:kb-mode/wireframe-tool {:viewport-key vk}}
               _ (flow/dispatch :app.keyboard.state/enter-mode modes)]
    [tools-column vk {:spotlight-tools [^{:key :element}
                                        [spotlight-button {:tool (tool/pri-tool :element) :class (css :cursor :pointer) :vk vk
                                                           :on-click #(flow/dispatch :board.wireframe.element.state/select-element-tool)}
                                         [icon {:icon :obj-wireframe-objects-20}]]
                                        ^{:key :frame}
                                        [spotlight-button {:tool (tool/pri-tool :frame) :class (css :cursor :pointer) :vk vk
                                                           :on-click #(flow/dispatch :board.wireframe.frame.state/select-frame-tool)}
                                         [icon {:icon :obj-wireframe-frames-20}]]]
                      :icon-tool [pri-tool-button vk :w-icon :hide-tips? (= :w-icon (active-tool-key))
                                  :on-click #(flow/dispatch :board.wireframe.icon.state/select-icon-tool)]}]
    (finally (leave-mode-later! modes))))

(defmethod toolbar-content* [:mode :wireframe] [vk _ _] [wireframe-toolbar vk])

(defn- draggable-spotlight-tool
  "A spotlight tool that can be dragged onto the board. Original: Bmh / ymh."
  [vk tool-key icon-key on-select]
  [spotlight-button {:tool (tool/pri-tool tool-key) :hide-tips? (<sub ::toolbar/tool-dragging? tool-key) :vk vk}
   [draggable-tool {:tool-key tool-key :on-select-tool on-select}
    [icon {:icon icon-key}]]])

(defn- card-toolbar
  "The card (tasks) mode's tools. Original: OBh."
  [vk]
  (r/with-let [modes {:kb-mode/task-tool {:viewport-key vk}}
               _ (flow/dispatch :app.keyboard.state/enter-mode modes)]
    [tools-column vk {:spotlight-tools [^{:key :task}
                                        [draggable-spotlight-tool vk :task :obj-card-outline-20
                                         #(flow/dispatch-sync :board.plan.task.state/select-task-tool)]
                                        ^{:key :stack}
                                        [draggable-spotlight-tool vk :stack :obj-stack-20
                                         #(flow/dispatch-sync :board.plan.stack.state/select-stack-tool)]]}]
    (finally (leave-mode-later! modes))))

(defmethod toolbar-content* [:mode :tasks] [vk _ _] [card-toolbar vk])

;; The notes mode's tools: the card tool and the stack tool. Original: the
;; [:mode :notes] toolbar-content* (main.js:495634), with Bmh and ymh. (Its
;; :kb-mode/notes-tool is never entered by the original, so nor is it here.)
(defmethod toolbar-content* [:mode :notes] [vk _ _]
  [tools-column vk {:spotlight-tools [^{:key :note}
                                      [draggable-spotlight-tool vk :note :obj-card-outline-20
                                       #(flow/dispatch-sync :board.plan.note.state/select-note-tool)]
                                      ^{:key :stack}
                                      [draggable-spotlight-tool vk :stack :obj-stack-20
                                       #(flow/dispatch-sync :board.plan.stack.state/select-stack-tool)]]}])

(defn- unselect-tool-button
  "Original: LVg."
  []
  [common.tooltip/tooltip {:tooltip "Unselect tool" :shortcut ["Esc"] :alignment :right :distance 10}
   [:button {:type :button
             ;; The original's css (mode colors, a rounded :before backdrop on hover/active).
             :class (str "us-dffb9b10 us-01721d62 us-0e0f8739 us-4b87eabf us-c1150a6e us-31c70bdf us-ca36272f "
                         "us-2902eba8 us-21ff63e8 us-1609f732 us-acdfbe15 us-56cf43da us-74e35bf9 us-4c18133e "
                         "us-089367ae us-5693fab4 us-886c9cf8 us-095ad1d2 us-18c54492 us-53606eab us-f24a24a4 "
                         "us-4bff2973 us-601513f5 us-6fe5832b us-fd271fe4 us-8f74960b us-07e0d72f us-652633f5 "
                         "us-a0500790 us-bb9e554e us-eeb66875 us-1ba541ce us-84ff43e2 us-f77c2efa us-232d9567")
             :on-click #(flow/dispatch :board.tool.state/unselect-tool)}
    [icon {:icon :close-16}]]])

(defn- swatch-button
  "Original: kWg."
  [{:keys [class style on-click tooltip shortcut active? active-style]} & children]
  [common.tooltip/tooltip {:tooltip tooltip :shortcut shortcut :alignment :right :distance 25}
   (into [:div {:class (cx (css :width "32px" :height "32px" :border-radius "6px" :box-sizing :border-box
                                :border-color "#0000" :border-width "1px" :border-style :solid :cursor :pointer
                                :display :flex :align-items :center :justify-content :center :margin-bottom "4px"
                                :position :relative :overflow :hidden :user-select :none "us-a5cd1dfa us-1dfa5a25")
                           (when-not active? [(css "&:hover" {:background-color (v :bg-menu-hover-elevated)})])
                           (when active? (css :background-color (v :bg-toolbar-selection)))
                           class)
                :style (merge style (when active? active-style))
                :on-click on-click}]
         children)])

(defn- sticky-icon
  "A sticky note in `color`. Original: jWg."
  [{:keys [color size theme class style] :or {size 40}}]
  (let [base (theme.model/csscol theme color)
        fill (if (theme.model/custom-color? theme color) base (red.color/tint base 0.6))
        lines (red.color/shade base 0.7)]
    [:svg {:width size :height size :view-box "0 0 40 40" :style style
           :class (cx (css :filter "drop-shadow(0 4px 4px #00000040)") class)}
     [:path {:d "M1 0a1 1 0 0 0-1 1v38a1 1 0 0 0 1 1h38-9l10-10V1a1 1 0 0 0-1-1H1Z" :fill fill}]
     [:path {:d "M40 30 30 40v-9a1 1 0 0 1 1-1h9Z" :fill (red.color/tint base 0.3) :opacity 0.8}]
     [:g {:opacity 0.4}
      [:rect {:x 6 :y 6 :width 9 :height 4 :rx 1 :fill lines}]
      [:rect {:x 17 :y 6 :width 10 :height 4 :rx 1 :fill lines}]
      [:rect {:x 29 :y 6 :width 5 :height 4 :rx 1 :fill lines}]
      [:rect {:x 6 :y 14 :width 15 :height 4 :rx 1 :fill lines}]]]))

(defn- sticky-color-swatch
  "Original: lWg."
  [{:keys [on-click color active? theme]}]
  [swatch-button {:tooltip (:name (theme.model/theme-color theme color)) :active? active? :on-click on-click
                  :class (css :width "36px" :height "36px")}
   [draggable-tool {:on-select-tool on-click :tool-key (keyword "simple-note" (name color))}
    [sticky-icon {:color color :theme theme :size 26 :class (css :cursor :pointer :filter :none)}]]])

(defmethod toolbar-content* [:tool :simple-note] [vk toolbar-mode _]
  (if (<sub ::toolbar/tool-dragging? :simple-note)
    (toolbar-content* vk toolbar-mode nil)
    (let [theme (theme.model/resolve-theme (<sub :theme.state/theme (:file-id vk)))
          active (<sub :board.simple-note.state/active-color)]
      [:<>
       [unselect-tool-button]
       [scroll-column {:class (css :padding-bottom "2px")}
        (for [color (<sub :board.simple-note.state/simple-note-colors (:file-id vk))]
          ^{:key color}
          [sticky-color-swatch {:color color :theme theme :active? (= active color)
                                :on-click (fn []
                                            (flow/dispatch :board.simple-note.state/set-last-color-choice color)
                                            (flow/dispatch-sync :board.simple-note.state/select-simple-note-tool :visible? false))}])]])))

(defn- card-icon
  "A card in `color`. Original: Amh."
  [{:keys [color theme width class style] :or {width 28}}]
  [:svg {:width width :view-box "0 0 40 24" :style style
         :class (cx (css :filter "drop-shadow(0 4px 4px #00000040)") class)}
   [:rect {:width 40 :height 24 :rx 2 :fill (theme.model/csscol theme color)}]
   [:g {:opacity 0.4}
    [:rect {:x 5 :y 5 :width 9 :height 4 :rx 1 :fill "#FFFFFF"}]
    [:rect {:x 16 :y 5 :width 5 :height 4 :rx 1 :fill "#FFFFFF"}]
    [:rect {:x 23 :y 5 :width 8 :height 4 :rx 1 :fill "#FFFFFF"}]]])

(defn- card-color-swatch
  "Original: Cmh."
  [{:keys [on-click color active? theme]}]
  [swatch-button {:tooltip (:name (theme.model/theme-color theme color)) :active? active? :on-click on-click
                  :class (css :width "36px" :height "28px")}
   [draggable-tool {:on-select-tool on-click :tool-key (keyword "task" (name color))}
    [card-icon {:color color :theme theme :class (css :cursor :pointer :filter :none)}]]])

;; Original: the [:tool :task] toolbar-content* (main.js:499009).
(defmethod toolbar-content* [:tool :task] [vk toolbar-mode _]
  (if (<sub ::toolbar/tool-dragging? :task)
    (toolbar-content* vk toolbar-mode nil)
    (let [theme (theme.model/resolve-theme (<sub :theme.state/theme (:file-id vk)))
          active (<sub :board.plan.task.state/active-color)]
      [:<>
       [unselect-tool-button]
       [scroll-column {:class (css :padding-bottom "2px")}
        (for [color (<sub :board.plan.task.state/tool-colors (:file-id vk))]
          ^{:key color}
          [card-color-swatch {:color color :theme theme :active? (= active color)
                              :on-click (fn []
                                          (flow/dispatch :board.plan.task.state/set-last-color color)
                                          (flow/dispatch-sync :board.plan.task.state/select-task-tool :visible? false))}])]])))

;; Original: the [:tool :note] toolbar-content* (main.js:495639): the card tool's
;; colors, as the task's.
(defn- note-color-swatch
  "Original: Cmh."
  [{:keys [on-click color active? theme]}]
  [swatch-button {:tooltip (:name (theme.model/theme-color theme color)) :active? active? :on-click on-click
                  :class (css :width "36px" :height "26px")}
   [draggable-tool {:on-select-tool on-click :tool-key (keyword "note" (name color))}
    [card-icon {:color color :theme theme :class (css :cursor :pointer :filter :none)}]]])

(defmethod toolbar-content* [:tool :note] [vk toolbar-mode _]
  (if (<sub ::toolbar/tool-dragging? :note)
    (toolbar-content* vk toolbar-mode nil)
    (let [theme (theme.model/resolve-theme (<sub :theme.state/theme (:file-id vk)))
          active (<sub :board.plan.note.state/active-color)]
      [:<>
       [unselect-tool-button]
       [scroll-column {:class (css :padding-bottom "2px")}
        (for [color (<sub :board.plan.note.state/tool-colors (:file-id vk))]
          ^{:key color}
          [note-color-swatch {:color color :theme theme :active? (= active color)
                              :on-click (fn []
                                          (flow/dispatch :board.plan.note.state/set-last-color-choice color)
                                          (flow/dispatch-sync :board.plan.note.state/select-note-tool :visible? false :color color))}])]])))

;; Tools with their own toolbar replace the mode's toolbar while active.

(def ^:private mode-active-colors
  "Original: Kyd (Lyd picks by the toolbar mode)."
  {:flowchart "oklch(54% 0.2478 301)" :wireframe "oklch(57% 0.220195 280)" :tasks "oklch(60% 0.1061 184)"})

(defn- rotate-badge
  "The corner badge of the active rotatable shape, whose tool turns when
  picked again. Original: EZg."
  [{:keys [style]}]
  [:svg {:class (css :position :absolute :top "1px" :right "1px" :width "10px" :height "10px" "us-dd5bb0a1 us-ca7e1e79")
         :style style :fill-rule :evenodd :clip-rule :evenodd :fill "#FFFFFF"}
   [:path {:d "M6.8015 1.85861L4.90485 0.140171C4.54553 -0.185392 4 0.0924154 4 0.60096V4.03785C4 4.54639 4.54553 4.8242 4.90485 4.49864L6.8015 2.78019C7.06617 2.54039 7.06617 2.09842 6.8015 1.85861Z"}]
   [:path {:d "M3.96588 3.0625C3.02552 3.0625 2.26172 3.82594 2.26172 4.76953C2.26172 5.71313 3.02552 6.47656 3.96588 6.47656C4.6559 6.47656 5.25223 6.06561 5.52028 5.47074C5.69045 5.0931 6.13454 4.9249 6.51219 5.09507C6.88983 5.26524 7.05803 5.70933 6.88786 6.08698C6.38664 7.19929 5.26801 7.97656 3.96588 7.97656C2.19544 7.97656 0.761719 6.5399 0.761719 4.76953C0.761719 2.99916 2.19544 1.5625 3.96588 1.5625C4.38009 1.5625 4.71588 1.89829 4.71588 2.3125C4.71588 2.72671 4.38009 3.0625 3.96588 3.0625Z"}]])

(defn- shape-picker-item
  "A shape in the shape tool's toolbar. Original: LZg."
  [vk {:keys [shape-type special? tooltip shortcut] icon-key :icon}]
  (let [select! (fn [dragging?] (flow/dispatch-sync :board.flowchart.tools.state/select-shape-tool shape-type
                                                    :dragging? dragging?))
        active? (= shape-type (:shape-type (<sub ::tool/active-pri-tool)))
        angle (<sub :board.flowchart.tools.state/shape-angle shape-type)]
    [swatch-button {:tooltip tooltip :shortcut shortcut :active? active? :on-click #(select! false)
                    :class (cx (css :margin-bottom "2px")
                               (when active? (css :border-color (v :border-subtle-elevated) :border-width "1px"
                                                  :border-style :solid)))
                    :active-style {:background-color (get mode-active-colors (<sub ::mode/toolbar-mode-for vk)
                                                          (:flowchart mode-active-colors))}}
     [draggable-tool {:on-select-tool select! :tool-key (keyword "shape" (name shape-type))}
      (if special?
        [icon {:icon icon-key :class (if active? (css :color (v :fg-on-color)) (css :color (v :fg-base-elevated)))}]
        [:svg {:width 20 :height 20 :view-box "0 0 20 20" :style {:transform (str "rotate(" angle "deg)")}}
         [shape-icon {:shape-type shape-type :size 20
                      :color (if active? "var(--us-fg-on-color-31249f46)" "var(--us-fg-base-elevated-88b39708)")}]])]
     (when (and active? (board.flowchart.tools.state/rotatable? shape-type)) [rotate-badge {}])]))

;; Original: the [:tool :shape] toolbar-content* (main.js:491422).
(defmethod toolbar-content* [:tool :shape] [vk toolbar-mode _]
  (if (<sub ::toolbar/tool-dragging? :shape)
    (toolbar-content* vk toolbar-mode nil)
    [:<>
     [unselect-tool-button]
     [scroll-column {:class (css :padding-bottom "4px")}
      (for [[t info] board.flowchart.tools.state/shape-tools]
        ^{:key t} [shape-picker-item vk (assoc info :shape-type t)])]]))

;; ---------------------------------------------------------------------------
;; The wireframe frame picker

(defn- unselect-tool-row
  "The picker's unselect button. Original: G2f."
  [{:keys [on-click tooltip]}]
  [common.tooltip/tooltip {:tooltip (or tooltip "Unselect tool") :shortcut [["Esc"]] :alignment :right :distance 10
                           :delay 500}
   [:button {:class (cx (css :background-color (v :bg-subtle-elevated) :color (v :fg-base-elevated) :cursor :pointer
                             :display :flex :align-items :center :flex-shrink 0 :height "32px" :padding-inline "12px")
                        [(css "&:hover" {:background-color (v :bg-toolbar-raised-hover)})]
                        [(css "&:active" {:background-color (v :bg-toolbar-raised-hover)})])
             :on-click (or on-click #(flow/dispatch :board.tool.state/unselect-tool))}
    [icon {:icon :close-16}]]])

(defn- list-button
  "A row of a toolbar list. Original: g3f."
  [{:keys [class style focused? disabled? on-click]} & children]
  (into [:button {:class (cx (css :display :flex :align-items :center :width "100%" :padding-block "6px"
                                  :padding-inline "4px" :background-color (v :bg-menu-elevated)
                                  :color (v :fg-base-elevated) :border-radius "4px" :height "32px")
                             (if (and focused? (not disabled?))
                               (css :border-color (v :border-toolbar-focus) :border-width "2px" :border-style :solid)
                               (css :border-color "#0000" :border-width "2px" :border-style :solid))
                             (css :outline-style :none)
                             [(css "&:focus" {:border-color (v :border-toolbar-focus) :border-width "2px" :border-style :solid})]
                             (if disabled?
                               (css :cursor :default)
                               (cx (css :cursor :pointer) [(css "&:hover" {:background-color (v :bg-menu-item-elevated-hover)})]))
                             class)
                  :style style
                  :disabled (boolean disabled?)
                  :on-click on-click}]
        children))

(def ^:private shortcut-chip-class
  "Original: h3f."
  (css :padding-block "2px" :padding-inline "3px" :min-width "20px" :height "20px" :display :flex
       :align-items :center :justify-content :center :margin-left :auto :border-radius "1.5px"))

(defn- list-item
  "An icon, name and shortcut row. Original: i3f."
  [{icon-key :icon :keys [name shortcut on-click focused? chip-opacity]}]
  [list-button {:on-click on-click :focused? focused?}
   [icon {:icon icon-key :class (css :flex-shrink 0 :margin-right "8px")}]
   [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500
                          :line-height 1 "us-86e79ae0")
                     (css :color (v :fg-base-elevated) :white-space :nowrap :overflow :hidden :text-overflow :ellipsis))}
    name]
   (when shortcut
     [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "12px" :font-weight 500
                            :line-height 1 "us-07b906f9")
                       shortcut-chip-class
                       (css :background-color (v :bg-toolbar-shortcut) :color (v :fg-base-elevated)))
            :style (when chip-opacity {:opacity chip-opacity})}
      shortcut])])

(defn- frame-picker
  "The device frames to place, numbered 1-9. Original: Nki (Iki)."
  [vk]
  (r/with-let [modes {:kb-mode/wireframe-frame {:viewport-key vk}}
               _ (flow/dispatch :app.keyboard.state/enter-mode modes)]
    [:<>
     [unselect-tool-row {}]
     [scroll-column {:class (css :padding "8px")}
      [:div {:class (css :display :grid :grid-template-rows "1fr" :row-gap "2px" :width "100%")}
       (for [[i f] (map-indexed vector board.frame.model/picker-frames)]
         ^{:key (:key f)}
         [list-item {:icon (:icon f) :name (:name f) :shortcut (when (< i 9) (str (inc i)))
                     :on-click #(flow/dispatch :board.frame.state/select-frame f :tracking/shortcut nil)}])]]]
    (finally (leave-mode-later! modes))))

;; ---------------------------------------------------------------------------
;; The All tools menu

(defn- key? [k ^js e] (or (= k (red.keyboard/key-name e)) (= k (.-key e))))

(defn- tool-search-input
  "Original: ZYg (H2f)."
  [{:keys [value on-change on-key-down search-el- search-focused-]}]
  [elevated {}
   [:div {:class (css :flex-shrink 0)}
    [fancy-input {:variant :search :auto-focus? true :placeholder "Search tools" :default-value value
                  :ref #(reset! search-el- %)
                  :on-focus #(reset! search-focused- true)
                  :on-blur #(reset! search-focused- false)
                  :on-change #(on-change (.. % -target -value))
                  :on-key-down (fn [e]
                                 (when-not (key? "esc" e)
                                   (.stopPropagation e)
                                   (on-key-down e)))}]]])

(defn- category-chip
  "The category being listed, removable. Original: J2f."
  [{:keys [label on-click]}]
  [tooltip {:tooltip "Remove filter" :alignment :right :distance 20}
   [:button {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500
                             :line-height 1 "us-86e79ae0")
                        "us-0133cae6"
                        (css :background-color (v :bg-accent-purple) :display :flex :align-items :center
                             :justify-content :center :border-radius "2px" :padding-top "2px" :padding-right "6px"
                             :padding-bottom "2px" :padding-left "11px" :color (v :fg-on-color) :cursor :pointer
                             :height "28px" :width "100%"))
             :on-click on-click}
    label
    [icon {:icon :chip-close-20 :class (cx (css :margin-left :auto :opacity ".6")
                                           [(css ".us-0133cae6:hover &" {:opacity 1})])}]]])

(defn- search-box*
  "Original: bZg."
  [{:keys [search-query on-search-query-change category-query on-category-remove on-key-down search-el-
           search-focused-]}]
  ;; Picking or clearing a category puts the focus back in the search.
  (red.react/use-effect (fn [] (some-> @search-el- .focus) nil) #js [category-query])
  [:div {:class (css :background-color (v :bg-toolbar-search))}
   (when category-query
     [:div {:class (css :padding-top "4px" :padding-inline "4px")}
      [category-chip {:label (:title (toolbar/toolbar-item category-query)) :on-click on-category-remove}]])
   [tool-search-input {:value search-query :on-change on-search-query-change :on-key-down on-key-down
                       :search-el- search-el- :search-focused- search-focused-}]])

(defn- on-search-key-down
  "Backspace at the start leaves the category; arrows move the focus; enter
  picks the focused item. Original: iZg."
  [^js e]
  (let [t (.-target e)]
    (when (and (zero? (.-selectionStart t)) (zero? (.-selectionEnd t)) (key? "backspace" e))
      (flow/dispatch :board.toolbar.add-menu.s/set-category-query nil)))
  (when (key? "up" e) (flow/dispatch :board.toolbar.add-menu.s/move-focus :up) (.preventDefault e))
  (when (key? "down" e) (flow/dispatch :board.toolbar.add-menu.s/move-focus :down) (.preventDefault e))
  (when (or (key? "enter" e) (key? "Enter" e)) (flow/dispatch-sync :board.toolbar.add-menu.s/select-focused)))

(defn- disabled-mark
  "Original: hod (the item's trailing mark when disabled)."
  []
  [icon {:icon :lock-outline-16}])

(defn- add-menu-item
  "Original: hZg."
  [{:keys [focused? show-category-name? search-focused? item object-limit-reached?]}]
  (let [{:keys [paywall? disabled? category-name parent? key title shortcut on-click disabled-tooltip always-available?]
         icon-key :icon} item
        disabled? (or disabled? (and object-limit-reached? (not always-available?)))
        dim (when disabled? (css :opacity ".5"))]
    [list-button {:focused? focused? :disabled? disabled? :on-click (when-not disabled? on-click)}
     [icon {:icon icon-key :class (cx (css :margin-right "8px" :flex-shrink 0) dim)}]
     [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500
                            :line-height 1 "us-86e79ae0")
                       (css :color (v :fg-base-elevated) :white-space :nowrap) dim)}
      title]
     (when (and show-category-name? category-name)
       [:div {:class (cx (css :color (v :fg-toolbar-muted) :margin-left "5px" :overflow :hidden
                              :text-overflow :ellipsis :white-space :nowrap)
                         dim)}
        (str "(" category-name ")")])
     (cond
       parent? [icon {:icon :chevron-right-16 :class (css :margin-left :auto :opacity ".5")}]
       ;; (:paywall? items show a "Pro" badge; none is offered locally.)
       paywall? nil
       disabled? [tooltip {:tooltip (or disabled-tooltip "Disabled") :alignment :top :distance 10}
                  [:div {:class (css :margin-left :auto :opacity ".5")} [disabled-mark]]]
       (and (<sub :board.toolbar.add-menu.s/show-shortcut? key) shortcut)
       (into [:<>]
             (map-indexed
              (fn [i k]
                ^{:key i}
                [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "12px" :font-weight 500
                                       :line-height 1 "us-07b906f9")
                                  shortcut-chip-class
                                  (css :background-color (v :bg-toolbar-shortcut) :color (v :fg-base-elevated))
                                  (if (zero? i) (css :margin-left :auto) (css :margin-left "5px"))
                                  (when search-focused? (css :opacity ".5")))}
                 k])
              shortcut)))]))

(defn- no-results
  "Original: I2f."
  []
  [:div {:class (cx (css :text-transform :uppercase :letter-spacing ".96px" :font-family "Dinsical,system-ui,sans-serif"
                         :font-size "12px" :font-weight 700 :line-height 1 "us-4d59aafc")
                    (css :color (v :fg-toolbar-muted) :padding-block "24px" :padding-inline "11px" :text-align :center))}
   "No results"])

(defn- add-menu-list
  "Original: jZg."
  []
  (r/with-let [search-el- (atom nil)
               search-focused- (r/atom false)]
    (let [focused-idx (<sub :board.toolbar.add-menu.s/focused-idx)
          search-query (<sub :board.toolbar.add-menu.s/search-query)
          limit-reached? (<sub :workspace.state.get/object-limit-reached?)
          category-query (<sub :board.toolbar.add-menu.s/category-query)
          overlapping (<sub :board.toolbar.add-menu.s/overlapping-results)
          search-focused? @search-focused-]
      [:<>
       [:f> search-box* {:search-query search-query :category-query category-query
                         :on-search-query-change #(flow/dispatch :board.toolbar.add-menu.s/set-search-query %)
                         :on-category-remove #(flow/dispatch :board.toolbar.add-menu.s/set-category-query nil)
                         :on-key-down on-search-key-down :search-el- search-el- :search-focused- search-focused-}]
       [scroll-column {:class (css :display :grid :grid-template-columns "1fr" :row-gap "2px" :padding "8px")}
        (when (<sub :board.toolbar.add-menu.s/no-results?) [no-results])
        (for [[i item] (map-indexed vector (cond->> (<sub :board.toolbar.add-menu.s/filtered-items)
                                             ;; Templates can't be inserted here (hYf).
                                             (not (<sub :board.template.state/show-pri-tool?))
                                             (remove #(= :add-template (:key %)))))]
          ^{:key (:key item)}
          [add-menu-item {:item item
                          :show-category-name? (and (not category-query) (contains? overlapping (:key item)))
                          :object-limit-reached? limit-reached?
                          :focused? (= focused-idx i)
                          :search-focused? search-focused?}])]])))

(defn- add-menu
  "Original: mZg."
  [vk]
  (r/with-let [modes {:kb-mode/add-menu {:viewport-key vk}}
               _ (flow/dispatch :app.keyboard.state/enter-mode modes)]
    [:<>
     [unselect-tool-row {:tooltip "Close menu"}]
     [add-menu-list]]
    (finally (leave-mode-later! modes))))

(defmethod toolbar-content* [:tool :add-menu] [vk _ _] [add-menu vk])

;; ---------------------------------------------------------------------------
;; The icon tool

;; The icon picker's look in the toolbar. Original: Oki.
(def ^:private icon-picker-appearance
  {:icon-vert-spacing 2
   :group-label-class (cx (css :text-transform :uppercase :letter-spacing ".96px" :font-family "Dinsical,system-ui,sans-serif"
                               :font-size "12px" :font-weight 700 :line-height 1 "us-4d59aafc")
                          (css :letter-spacing "1px"))
   :icon-size 28
   :icon-horiz-spacing 2
   :set-class (css :padding-block "6px" :padding-inline "4px" :height "32px" :border-radius "4px" :border-color "#0000"
                   :border-width "2px" :border-style :solid)
   :icon-deco? true
   :selected-set-x-class (css :left "2px" :top "2px")
   :cols 5
   :focused-set-class (css :border-color (v :border-focus-elevated) :border-width "2px" :border-style :solid)
   :search-field-class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400
                                :line-height 1 "us-65b66b62")
                           (css :padding-block "8px" :padding-inline "12px" :height "44px" :line-height "19px"))
   :sets-class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400 :line-height 1
                        "us-65b66b62")
                   (css :padding "8px" :gap "2px"))
   :icon-grid-vert-padding 6
   :set-wrapper-class (css :padding 0 :margin 0)
   :icon-padding 4
   :focused-icon-class (css :box-shadow "inset 0 0 0 2px var(--border-focus-elevated)")
   :selected-set-class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400
                                :line-height 1 "us-65b66b62")
                           (css :background-color (v :bg-accent-purple) :height "28px" :display :flex :align-items :center
                                :padding-inline "8px" :margin-top "4px" :margin-inline "4px"))
   :focused-icon-color "currentColor"
   :icon-grid-horiz-padding 6})

(defn- icon-tool-picker
  "Original: Pki (and RDf for the board's). Picking an icon makes it the object the tool places;
  with touch the placeholder isn't shown until it is dragged."
  [{:keys [appearance instance-id select-event]}]
  [:<>
   [unselect-tool-row {}]
   [icon-views/picker {:instance-id instance-id
                       :appearance (merge icon-picker-appearance appearance)
                       :on-select (fn [icon-name & {:keys [touch?]}]
                                    (flow/dispatch select-event icon-name (not touch?)))
                       :on-cancel #(flow/dispatch :board.tool.state/unselect-tool %)}]])

;; Original: the [:tool :icon] toolbar-content* (main.js:507030).
(defmethod toolbar-content* [:tool :icon] [_ _ _]
  [icon-tool-picker {:instance-id :icon-picker/board-toolbar :select-event :board.icon.state/select-icon}])

;; Original: the [:tool :w-icon] toolbar-content* (main.js:507106).
(defmethod toolbar-content* [:tool :w-icon] [_ _ _]
  [icon-tool-picker {:instance-id :icon-picker/wireframe-toolbar :appearance {:icon-deco? false}
                     :select-event :board.wireframe.icon.state/select-icon}])

;; Original: the [:tool :frame] toolbar-content* (main.js:506974). (The
;; section tool, a frame tool too, comes with its frame chosen.)
(defmethod toolbar-content* [:tool :frame] [vk toolbar-mode active-tool]
  (if (or (<sub :board.frame.state/selected-frame) (= :section (:key active-tool)))
    (toolbar-content* vk toolbar-mode nil)
    [frame-picker vk]))

;; Original: the [:tool :frame] toolbar width (main.js:506970).
(defmethod toolbar/toolbar-width-for-key [:tool :frame] [{:keys [selected-frame]}]
  (if selected-frame 44 220))

(defn- element-picker
  "The wireframe components, searchable: the first found is focused, arrows
  move the focus and enter picks it. Original: the components picker of the
  [:tool :element] toolbar-content*."
  [vk]
  (r/with-let [search-focused- (r/atom false)
               modes {:kb-mode/wireframe-tool {:viewport-key vk}}
               _ (flow/dispatch :app.keyboard.state/enter-mode modes)]
    (let [elements (<sub :board.wireframe.element.state/filtered-elements)
          focused (<sub :board.wireframe.element.state/focused-element)
          chip-opacity (when @search-focused- ".5")]
      [:<>
       [unselect-tool-row {}]
       [elevated {}
        [:div {:class (css :flex-shrink 0)}
         [fancy-input {:variant :search :auto-focus? true :placeholder "Search components"
                       :on-focus #(reset! search-focused- true)
                       :on-blur #(reset! search-focused- false)
                       :on-change #(flow/dispatch :board.wireframe.element.state/search (.. % -target -value))
                       :on-key-down (fn [e]
                                      (when-not (key? "esc" e)
                                        (.stopPropagation e)
                                        (when (key? "up" e)
                                          (flow/dispatch :board.wireframe.element.state/move-focus :up)
                                          (.preventDefault e))
                                        (when (key? "down" e)
                                          (flow/dispatch :board.wireframe.element.state/move-focus :down)
                                          (.preventDefault e))
                                        (when (or (key? "enter" e) (key? "Enter" e))
                                          (flow/dispatch-sync :board.wireframe.element.state/select-focused))))}]]]
       [scroll-column {:class (css :padding "8px")}
        [:div {:class (css :display :grid :grid-template-rows "1fr" :row-gap "2px" :width "100%")}
         (for [{:keys [id name icon shortcut]} elements]
           ^{:key id}
           [list-item {:icon icon :name name :shortcut (some-> shortcut .toUpperCase)
                       :focused? (= id focused)
                       :chip-opacity chip-opacity
                       :on-click #(flow/dispatch :board.wireframe.element.state/select-element id)}])]]])
    (finally (leave-mode-later! modes))))

;; Original: the [:tool :element] toolbar-content*.
(defmethod toolbar-content* [:tool :element] [vk _ _] [element-picker vk])

(defmethod toolbar/toolbar-width-for-key [:tool :element] [_] 220)

(def ^:private fg-on-color "var(--us-fg-on-color-31249f46)")
(def ^:private fg-base-elevated "var(--us-fg-base-elevated-88b39708)")
(def ^:private bg-toolbar-segmented "var(--us-bg-toolbar-segmented-a3d8d296)")

(defn- freehand-tool-card
  "A freehand tool's picture, which selects it. While the tool isn't active,
  its tooltip points at a marker beside the picture. Original: CWg."
  [{:keys [tool class right? shortcut] tip :tooltip} [comp attrs]]
  (r/with-let [marker- (r/atom nil)]
    (let [active? (<sub :board.tool.state/active-sec-tool-type? tool)]
      [red.react/provider {:context common.tooltip/anchor-context :value (when-not active? marker-)}
       [:div {:class "us-4bff2973 us-095ad1d2 us-1bc3df7c"}
        [:div {:ref #(reset! marker- %)
               :class (str "us-29a0b051 us-69ddd4de " (if right? "us-99005911" "us-27d1a86b") " us-dfd90de8 us-e2682575")}]
        [tooltip {:tooltip tip :shortcut shortcut :alignment :right :distance (if active? 10 6)}
         [comp (merge {:on-click #(flow/dispatch :board.freehand.state/select-freehand-tool tool)
                       :class (cx (cond active? "us-e875183f us-089367ae us-31dca1a2 us-fc68b5f2 us-011da451"
                                        right? "us-e875183f us-9bfd8a0a us-089367ae us-27a11077 us-011da451"
                                        :else (str "us-e875183f us-9bfd8a0a us-089367ae us-99e44686 us-27a11077 "
                                                   "us-048c998c us-011da451"))
                                  class)}
                      attrs)]]]])))

(defn- select-freehand-tool-on-key
  "The handler of a freehand toolbar key (f1): selects `kind` (nil for the last
  pen or marker) and consumes the key. Original: the f1 handlers in JWg, KWg and
  S5 [:tool :freehand]."
  [kind keystring]
  (fn [] (flow/dispatch :board.freehand.state/select-freehand-tool kind {:shortcut keystring}) true))

(defn- freehand-tools
  "The pen, highlighter and eraser. Original: mcn, EWg, GWg, JWg."
  []
  [:div {:class (cx (css :width "100%" :margin-left "-5px" :overflow :hidden :display :flex :flex-direction :column
                         :align-items :flex-end :gap "10px"))}
   [freehand-tool-card {:tool :freehand/pen :tooltip "Marker" :shortcut ["H"]} [board.freehand.views.pens/pen]]
   [freehand-tool-card {:tool :freehand/marker :tooltip "Highlighter" :shortcut [board.contextbar.views.controls/shift-key "H"]}
    [board.freehand.views.pens/marker]]
   [freehand-tool-card {:tool :freehand/eraser :tooltip "Eraser" :shortcut ["E"]} [board.freehand.views.pens/eraser]]
   [kb/bindings {"e" (select-freehand-tool-on-key :freehand/eraser "e")}]])

(defn- stroke-icon
  "A stroke of the pen or marker. Original: yWg."
  [{:keys [deco type narrow? color]}]
  [:div {:class (str "us-7c5ecf85 us-f24a24a4 us-095ad1d2 us-53606eab us-18c54492 " (if narrow? "us-e1231642" "us-ff67b874"))}
   [:svg {:width 20 :height 20 :stroke-width (cond (= type :marker) 12 (= deco :outline) 3 :else 7)
          :class (when (= type :marker) "us-2b68105a")
          :style {:stroke (or color fg-on-color)}}
    [:line {:x1 5 :y1 16 :x2 15 :y2 4}]]])

(defn- stroke-option
  "Original: OWg (with PWg and QWg)."
  [{:keys [deco tooltip first? last?]}]
  (let [active? (= deco (<sub :board.freehand.state/active-deco (<sub :board.tool.state/active-sec-tool-type)))]
    [board.contextbar.views.controls/button
     {:tooltip tooltip :raw-contents? true :in-group? true :last? last? :active? active?
      :omit-group-separator? true
      :style (merge {:border-top-left-radius (when first? 6) :border-top-right-radius (when first? 6)
                     :border-bottom-left-radius (when last? 6) :border-bottom-right-radius (when last? 6)}
                    (when-not active? {:background-color bg-toolbar-segmented}))
      :tooltip-args {:alignment :right :distance 18}
      :on-click #(flow/dispatch :board.freehand.state/set-last-deco-choice deco)}
     [stroke-icon {:deco deco :type :pen :narrow? true :color (if active? fg-on-color fg-base-elevated)}]]))

(defn- stroke-picker
  "Original: RWg."
  []
  [:div {:class "us-095ad1d2 us-18c54492 us-adc3482a us-4c8942f4"}
   [stroke-option {:deco :outline :tooltip "Thin marker" :first? true}]
   [stroke-option {:deco :fill :tooltip "Thick marker" :last? true}]])

(defn- detect-shapes-button
  "Original: SWg."
  []
  (let [detect? (<sub :board.freehand.state/detect-shapes?)]
    [board.contextbar.views.controls/button
     {:active? detect? :last? true :first? true :in-group? true :omit-group-separator? true
      :on-click #(flow/dispatch :board.freehand.state/set-detect-shapes (not detect?))
      :style (cond-> {:margin "5px 0 10px" :width 28} (not detect?) (assoc :background-color bg-toolbar-segmented))
      :tooltip-args {:alignment :right :distance 18}
      :tooltip "Detect shapes"}
     [icon {:icon :shapes-outlined-20 :color (if detect? fg-on-color fg-base-elevated)}]]))

(defn- color-picker-swatches
  "The palette preview on the color picker button. Original: rWg."
  []
  (let [kind (<sub :board.tool.state/active-sec-tool-type)
        hidden (if (= kind :freehand/marker) #{:white :light-gray :silver} #{})
        theme (<sub :theme.state/theme (<sub :items.state.select/item-id))]
    (into [:div {:class "us-e1231642 us-7c5ecf85 us-e2682575 us-095ad1d2 us-8153fe30 us-12a08bb9"}]
          (for [color board.simple-note.state/colors]
            [:div {:class "us-61b013f4 us-381f9610 us-92cab5c4 us-5bcc6666"
                   :style {:background-color (when-not (hidden color)
                                               (theme.model.token/token->csscol :freehand-stroke color theme :light))}}]))))

(defn- freehand-color-picker
  "Original: uWg."
  []
  (let [open? (<sub :app.context-menu.state/menu-open? :menu-id :board.freehand.views.color/color-picker)
        btn [:div {:class "us-a1a96f05 us-10d6ac55 us-089367ae us-869514cb us-032998ea us-46d770c6 us-9a3fae09"
                   :on-click (fn [^js e]
                               (context-menu/show! e :board.freehand.views.color/color-picker
                                                   {:rect (red.dom/bounding-rect (.-target e))
                                                    :menu-style {:overflow-y :visible}}))}
             [:div {:class "us-4286499f us-44a0e978 us-571392bc us-095ad1d2 us-18c54492 us-53606eab"}
              [color-picker-swatches]]]]
    [tooltip (when-not open? {:tooltip "Color picker" :alignment :right :distance 12}) btn]))

(defn- freehand-color-swatch
  "Original: pWg (with M0f)."
  [{:keys [color theme active-color on-select]}]
  (let [active? (= color active-color)]
    [tooltip {:tooltip (:name (theme.model/theme-color (theme.model/resolve-theme theme) color)) :alignment :right :distance 15}
     [:div {:class "us-095ad1d2 us-089367ae us-53606eab us-46d770c6 us-faac27e1 us-71af4ef3 us-4bff2973 us-bf33847e us-4408b1ee"
            :on-click #(on-select color)}
      [:svg {:width 22 :height 22 :class "us-e2682575" :view-box "0 0 22 22"}
       [:circle {:cx 11 :cy 11 :r 10 :fill (theme.model.token/token->csscol :freehand-stroke color theme :light)
                 :stroke-width (if active? 2 1)
                 :style {:stroke (cond active? "currentColor"
                                       (= color :white) "rgba(0,0,0,.15)"
                                       :else "var(--us-border-subtle-elevated-93bac843)")}}]]]]))

(defn- freehand-colors
  "Original: vWg (with qWg)."
  []
  (let [kind (<sub :board.tool.state/active-sec-tool-type)
        used (<sub :board.freehand.state/used-colors kind)
        theme (<sub :theme.state/theme (<sub :items.state.select/item-id))
        active (<sub :board.freehand.state/active-color kind)]
    (when (nil? used) (flow/dispatch :board.freehand.state/init-used-colors))
    [:<>
     [freehand-color-picker]
     (when (seq used)
       (into [:div {:class "us-4976c5c0 us-5879e383 us-18c54492 us-553c9dd1 us-306df279"}]
             (for [color used]
               ^{:key color}
               [freehand-color-swatch {:color color :theme theme :active-color active
                                       :on-select #(flow/dispatch :board.freehand.state/set-last-color-choice %)}])))]))

(defmethod toolbar-content* [:tool :freehand] [_ _ _]
  ;; Original: S5 [:tool :freehand].
  (let [kind (<sub :board.tool.state/active-sec-tool-type)
        drawing? (board.freehand.state/drawing-tools kind)]
    [:<>
     [unselect-tool-button]
     [kb/bindings {"q" (fn [] (flow/dispatch :board.tool.state/unselect-tool {:shortcut "q"}) true)}]
     [scroll-column {:class (css :padding "10px 0") :container-style {:width 59}}
      [freehand-tools]
      [:div {:class "us-095ad1d2 us-18c54492 us-18434d4a us-4c8942f4"
             :style {:margin-left -15 :width (toolbar/toolbar-width {})}}
       [freehand-tool-card {:tool :freehand/lasso :class "us-70256366" :right? true :tooltip "Selector" :shortcut ["S"]}
        [icon {:icon :freehand-selection-40 :color fg-base-elevated}]]
       [kb/bindings {"s" (select-freehand-tool-on-key :freehand/lasso "s")}]
       (when drawing? [divider {:class "us-b9f99021 us-4ccb933c"}])
       (when drawing? [detect-shapes-button])
       (when (<sub :board.freehand.state/show-stroke-picker?) [stroke-picker])
       (when (<sub :board.freehand.state/show-color-picker?) [freehand-colors])]]
     (when-not drawing? [kb/bindings {"esc" (select-freehand-tool-on-key nil "esc")}])]))

;; What a viewer sees: Select and Pan. Original: S5 [:mode :view].
(defmethod toolbar-content* [:mode :view] [vk _ _]
  [scroll-column {:class (css :padding "5px")}
   [select-tool-button vk]
   [pan-tool-button vk]])

;; What a commenter sees: Select and Pan, then the comment tool.
;; Original: S5 [:mode :comment].
(defmethod toolbar-content* [:mode :comment] [vk _ _]
  [scroll-column {:class (css :padding "5px")}
   [select-and-pan vk]
   [pri-tool-button vk :comment :class (css :margin-bottom "4px")
    :on-click #(flow/dispatch ::tool/select-pri-tool :comment)]])

(defmulti toolbar-overflow "Original: hOg." (fn [toolbar-mode active-tool] (toolbar/toolbar-key {:toolbar-mode toolbar-mode :active-tool active-tool})))
(defmethod toolbar-overflow :default [_ _] :hidden)
(defmethod toolbar-overflow [:tool :freehand] [_ _] :visible)

(defmulti toolbar-views*
  "Extra views next to the toolbar for a tool type. Original: toolbar-views* (lOg)."
  (fn [_vk _toolbar-mode active-tool] (:type active-tool)))
(defmethod toolbar-views* :default [_ _ _] nil)

(defn- submenu-pos
  "Beside the connector button. Original: tOg."
  []
  (when-let [el (js/document.getElementById "connector-toolbar-button")]
    (let [r (.getBoundingClientRect el)]
      {:left (+ (.-x r) (.-width r) (/ (- 44 (.-width r)) 2))
       :top (- (+ (.-y r) (/ (.-height r) 2)) 29)})))

(defn- connector-submenu-item
  "Original: xOg."
  [{:keys [active? tooltip on-click icon-name]}]
  [common.tooltip/tooltip {:tooltip tooltip :alignment :right :distance 20}
   [:div {:class "us-e1231642 us-0ac7f555 us-089367ae us-4bff2973 us-571392bc us-032998ea us-f24a24a4 us-095ad1d2 us-18c54492 us-53606eab"
          :style (cond-> {:color (if active? "var(--us-fg-on-color-31249f46)" "var(--us-fg-base-elevated-88b39708)")
                          "-webkit-tap-highlight-color" "rgba(0,0,0,0)"
                          :border (str "1px solid " (if active? "var(--us-border-subtle-elevated-93bac843)" "rgba(0,0,0,0)"))}
                   active? (assoc :background-color "oklch(0.54 0.25 301)"))
          :on-click on-click}
    [icon {:icon icon-name}]]])

(defn- connector-submenu*
  "Elbow or straight lines, beside the connector button while its tool is
  active. Original: BOg."
  []
  (let [[pos set-pos] (red.react/use-state nil)
        mode (<sub :board.connector.state.add/user-connector-mode)]
    (red.react/use-effect (fn [] (set-pos (submenu-pos)) nil) #js [])
    (let [{:keys [top left] :or {top 0 left 0}} pos]
      [:div {:id "connector-submenu" :role "menu"
             :class "us-b714648c us-cb9d2777 us-795f0aa8 us-293fc5de us-af9ddb49 us-6dcb5fee us-cdb74718 us-caf918ee us-1cc00333 us-14d2eb58 us-095ad1d2 us-4c8942f4 us-18c54492 us-c54f19f1"
             :style {"--shortcut-bg-color" "var(--us-bg-shortcut-elevated-d8f0b109)"
                     "--shortcut-color" "var(--us-fg-base-elevated-88b39708)"
                     :top top :left left}}
       (for [{:keys [k icon-name title]} [{:k :elbow :icon-name :connector-elbow-16 :title "Elbow"}
                                          {:k :straight :icon-name :connector-straight-16 :title "Straight"}]]
         ^{:key k}
         [connector-submenu-item {:active? (= mode k) :tooltip title :icon-name icon-name
                                  :on-click #(flow/dispatch :board.connector.state.add/set-user-connector-mode k)}])])))

(defmethod toolbar-views* :connector [_ _ _] [:f> connector-submenu*])

(defn- panel
  "Original: iOg."
  [vk toolbar-mode active-tool]
  (let [key (toolbar/toolbar-key {:toolbar-mode toolbar-mode :active-tool active-tool})]
    [:div {:on-mouse-enter #(flow/dispatch ::toolbar/set-cursor-on-toolbar true :quiet)
           :on-mouse-leave #(flow/dispatch ::toolbar/set-cursor-on-toolbar false :quiet)
           :class (cx (css :position :absolute :left "20px" :top "20px")
                      (when-not (or (<sub :red.content-size/mini?)
                                    (contains? #{:add-menu :icon :element} (:type active-tool))
                                    (contains? #{:view :comment} toolbar-mode))
                        (css :min-height "225px"))
                      (css :max-height "calc(100% - 96px)" :display :flex :flex-direction :column :z-index 20
                           :background-color (v :bg-menu-elevated)
                           :box-shadow "0 2px 8px 0 var(--shadow-toolbar-col), var(--bar-inset-hairline)"
                           :border-radius "10px"))
           :style {:width (toolbar/toolbar-width {:toolbar-key key
                                                  :selected-frame (or (<sub :board.frame.state/selected-frame)
                                                                      (= :section (:key active-tool)))})
                   :overflow (name (toolbar-overflow toolbar-mode active-tool))}}
     [:div {:class (css :user-select :none :display :flex :flex-direction :column :flex 1 :min-height 0)}
      [toolbar-content* vk toolbar-mode active-tool]]]))

(defn toolbar
  "Original: mOg. (The original reads the viewport key from context; it's
  passed down here.)"
  [vk]
  (let [toolbar-mode (<sub ::mode/toolbar-mode-for vk)
        active-tool (<sub ::tool/active-pri-tool)]
    [:<>
     [:div {:class (cx (css :position :absolute :top 0 :bottom 0 :left 0 :overflow :visible)
                       (when (and (<sub :board.viewport.pan.state/quick-pan-mode?)
                                  (not (<sub :board.viewport.pan.state/persistent-quick-pan?)))
                         (css :pointer-events :none)))
            :role :toolbar
            :aria-orientation :vertical}
      [elevated {} [panel vk toolbar-mode active-tool]]]
     [toolbar-views* vk toolbar-mode active-tool]]))
