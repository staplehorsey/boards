(ns board.toolbar.views
  "The board toolbar on the left: the mode switcher, then the tools of the
  current mode (or of the active tool). Original: board.toolbar.views (mOg,
  iOg, toolbar-content*, toolbar-views*, main.js:309675-309730, 490246-490275)
  and the tool buttons it is built from (P2f, K2f, T5, FMg, d3f, O3,
  main.js:286145-286400, 479627-479800)."
  (:require [app.keyboard.state]
            [board.connector.state]
            [board.flowchart.tools.state]
            [board.frame.section.state]
            [board.freehand.state]
            [board.icon.state]
            [board.link.state]
            [board.mindmap.state]
            [board.plan.stack.state]
            [board.plan.task.state]
            [board.wireframe.element.state]
            [board.wireframe.frame.state]
            [board.wireframe.icon.state]
            [board.sidebar.templates.state]
            [board.simple-note.state]
            [board.template.state]
            [board.text.object.state]
            [board.tool.state :as tool]
            [board.toolbar.add-menu.s]
            [board.toolbar.mode.state :as mode]
            [board.toolbar.state :as toolbar]
            [board.toolbar.views.shared :as shared]
            [board.viewport.pan.state]
            [common.button :as button]
            [common.elevated :refer [elevated]]
            [common.icon :refer [icon]]
            [common.resize :as resize]
            [common.tooltip :refer [tooltip]]
            [red.content-size]
            [reagent.core :as r]
            [red.color]
            [theme.model]
            [theme.state]
            [task.features]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]))

(defn- tooltip-shortcut
  "Tool shortcuts are key vectors ([\"defmod\" \"alt\" \"T\"]): one key group."
  [shortcut]
  (if (vector? shortcut) [shortcut] shortcut))

;; ---------------------------------------------------------------------------
;; Buttons

(defn- tool-button
  "A toolbar button. Original: P2f."
  [{:keys [limit-reached? disabled? tooltip active? hide-tips? shortcut on-click style id class vk] icon-name :icon}]
  ;; TODO(port): the plan-limit tooltip (N2f) when disabled by the object limit.
  [common.tooltip/tooltip {:tooltip (when-not hide-tips? tooltip)
                           :shortcut (when-not hide-tips? (tooltip-shortcut shortcut))
                           :alignment :right
                           :distance 16}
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
        limit-reached? false ;; TODO(port): :workspace.state.get/object-limit-reached?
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
        disabled? (boolean (:disabled? tool))
        label (or (when disabled? (:disabled-tooltip tool)) tooltip (:tooltip tool))]
    [common.tooltip/tooltip {:tooltip (when-not hide-tips? label)
                             :shortcut (when (and (not hide-tips?) (not disabled?))
                                         (tooltip-shortcut (or shortcut (:shortcut tool))))
                             :alignment :right
                             :distance 16}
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
  the board. A second, hidden copy animates back after a drop.
  Original: d3f/e3f."
  [{:keys [on-select-tool tool-key disabled?]} child]
  (r/with-let [pressed? (r/atom false)]
    (let [dragging? (<sub ::toolbar/tool-dragging? tool-key)
          on-toolbar? (<sub ::toolbar/cursor-on-toolbar?)
          [tag props more] (split-hiccup child)
          ;; The copy waits off to the left while the pointer is on the toolbar.
          press-handlers (when-not disabled?
                           ;; TODO(port): dragging the tool onto the board (d3f's move/leave/touch
                           ;; handlers, :board.movable.views.add/add-finish).
                           {:on-mouse-down (fn [e] (.preventDefault e) (reset! pressed? true))
                            :on-mouse-up (fn [] (when @pressed? (on-select-tool false)) (reset! pressed? false))})
          ;; The copy waits off to the left while the pointer is on the toolbar.
          ;; Until the first render after the pointer arrives it still covers
          ;; the icon, so it takes the press as well.
          ghost (-> props
                    (update :class cx (css :transition "left .1s ease-in") (css :position :absolute)
                            (if dragging? (css :opacity 1) (css :opacity 0)))
                    (update :style merge {:left (if on-toolbar? -60 :auto)})
                    (merge press-handlers {:on-click #(.stopPropagation %)}))
          handle (merge props
                        {:class (cx (:class props) (css :touch-action :none)
                                    (cond disabled? (css :cursor :default) @pressed? (css :cursor :grabbing) :else (css :cursor :grab)))
                         :style (:style props)
                         :on-click #(.stopPropagation %)}
                        press-handlers)]
      [:<>
       (into [tag ghost] more)
       (into [tag handle] more)])))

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
  ;; TODO(port): wheel events stay in the toolbar instead of zooming the board (ZP).
  [resize/observer {:on-resize measure!}
   [:div {:ref #(reset! scroll-el- %)
          :on-scroll measure!
          :class (cx (css :scrollbar-width :none :-ms-overflow-style :none "&::-webkit-scrollbar" {:width 0 :display :none}
                          "us-a1de7c0e")
                     (css :overflow-x :hidden :overflow-y :auto))
          :style container-style}
    (into [:div {:class (cx (css :display :flex :flex-direction :column :align-items :center :padding-block "6px"
                                 :padding-inline "5px")
                            class)
                 :style style}]
          contents)]])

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

(defn- select-and-pan
  "Original: xZg, uZg, wZg."
  [vk]
  [:<>
   [tool-button {:icon :cursor-20
                 :tooltip "Select"
                 :shortcut "esc"
                 :active? (<sub ::shared/selection-tool-active?)
                 :on-click #(flow/dispatch ::shared/select-selection-tool)
                 :class (css :margin-bottom "4px")
                 :vk vk}]
   [tool-button {:icon :hand-20
                 :tooltip "Pan"
                 :shortcut "space"
                 :active? (<sub ::shared/pan-tool-active?)
                 :on-click #(flow/dispatch ::shared/select-pan-tool)
                 :class (css :margin-bottom 0)
                 :vk vk}]
   [divider {:class (css :margin-block "4px")}]])

(defn- spotlight-group
  "Original: g4m."
  [& children]
  [:div {:class (css :margin-bottom "4px")} (into [:<>] children) [divider {}]])

(defn- active-tool-key [] (:key (<sub ::tool/active-pri-tool)))

(defn- template-tip
  "The \"Find templates here\" tip by the template button; leaving it
  resets the first-close flag of the templates sidebar. Original: RYg.
  TODO(port): the tip itself (p3f), shown after the user first closes the
  templates sidebar."
  []
  (r/with-let [_ nil]
    nil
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
   ;; TODO(port): hidden while editing in a sandbox (:file.state.sandbox/sandbox-edit?).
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
    ;; TODO(port): the comment tool when the plan's object limit is reached.
    (into [spotlight-group] spotlight-tools)
    [more-tools vk {:icon-tool icon-tool}]]])

(defn- shape-preview-path
  "A :rect shape's outline fitted to a 20px icon: the rect drawn with icon
  rounding (radius 1.5)."
  []
  (let [x 2 y 4.5 w 16 h 11 r 1.5 k 0.82843]
    (str "M" (+ x r) "," y "h" (- w (* 2 r)) "c" k ",0 " r "," (- r k) " " r "," r
         "v" (- h (* 2 r)) "c0," k " " (- (- r k)) "," r " " (- r) "," r
         "h-" (- w (* 2 r)) "c" (- k) ",0 " (- r) "," (- (- r k)) " " (- r) "," (- r)
         "v-" (- h (* 2 r)) "c0," (- k) " " (- r k) "," (- r) " " r "," (- r) "z")))

(defn- shape-preview
  "The picked shape drawn as the shape tool's icon. Original: PKg (the shape
  rendered with :icon? :no-fill? and a 1.5 outline).
  TODO(port): shape types other than :rect."
  [color]
  [:svg {:width 20 :height 20 :view-box "0 0 20 20"}
   [:g
    [:path {:d (shape-preview-path) :data-stroke (str "stroke-outline-no-fill/" color) :fill "none"
            :stroke-width 1.5 :stroke color}]
    [:g {:class "content"}
     [:g [:g [:g [:g [:text {:data-fill (str "text/" color) :fill "oklch(33% 0.03 248)"}
                      [:tspan {:font-family "Dinsical, system-ui, sans-serif" :font-style :normal :font-weight :normal
                               :x 10 :y 15}]]]]]]]]])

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
      (if (= :rect user-selected)
        (shape-preview (if (<sub :board.tool.state/active-pri-tool? t)
                         "var(--us-fg-on-color-31249f46)"
                         "var(--us-fg-base-elevated-88b39708)"))
        [icon {:icon :obj-shapes-20}])]]))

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

(defn- unselect-tool-button
  "Original: LVg."
  []
  [common.tooltip/tooltip {:tooltip "Unselect tool" :shortcut [["Esc"]] :alignment :right :distance 10}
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
        (for [color board.simple-note.state/colors]
          ^{:key color}
          [sticky-color-swatch {:color color :theme theme :active? (= active color)
                                :on-click (fn []
                                            (flow/dispatch :board.simple-note.state/set-last-color-choice color)
                                            (flow/dispatch-sync :board.simple-note.state/select-simple-note-tool :visible? false))}])]])))

;; Tools with their own toolbar replace the mode's toolbar while active.
;; TODO(port): their content: the shape picker (shapes by category), the
;; freehand toolbar (pen, marker, lasso, eraser, colors) and the wireframe
;; frame picker (Nki).
(defmethod toolbar-content* [:tool :shape] [_ _ _]
  [:<> [unselect-tool-button] [scroll-column {}]])

(defmethod toolbar-content* [:tool :freehand] [_ _ active-tool]
  ;; Original: vWg (its color row reads the used colors, gathered once).
  (when (nil? (<sub :board.freehand.state/used-colors (:freehand-type active-tool :freehand/pen)))
    (flow/dispatch :board.freehand.state/init-used-colors))
  [:<> [unselect-tool-button] [scroll-column {}]])

;; A frame tool with its frame chosen (the section tool comes with one) shows
;; the mode's toolbar; the original reads :board.frame.state/selected-frame
;; (Imf) off the tool, which the section tool's select event sets.
(defmethod toolbar-content* [:tool :frame] [vk toolbar-mode active-tool]
  (if (= :section (:key active-tool))
    (toolbar-content* vk toolbar-mode nil)
    [:<> [unselect-tool-button] [scroll-column {}]]))

;; TODO(port): the notes, view and comment mode toolbars, and the icon and
;; add-menu tool toolbars.

(defmulti toolbar-overflow "Original: hOg." (fn [toolbar-mode active-tool] (toolbar/toolbar-key {:toolbar-mode toolbar-mode :active-tool active-tool})))
(defmethod toolbar-overflow :default [_ _] :hidden)
(defmethod toolbar-overflow [:tool :freehand] [_ _] :visible)

(defmulti toolbar-views*
  "Extra views next to the toolbar for a tool type. Original: toolbar-views* (lOg)."
  (fn [_vk _toolbar-mode active-tool] (:type active-tool)))
(defmethod toolbar-views* :default [_ _ _] nil)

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
           :style {:width (toolbar/toolbar-width {:toolbar-key key})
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
