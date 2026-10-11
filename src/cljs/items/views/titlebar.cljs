(ns items.views.titlebar
  "The titlebar above an item: breadcrumbs, item icon, title and the item
  actions on the left, and per-type actions on the right.
  Original: items.views.titlebar (main.js:304471-305045, 488291-488350) and
  the titlebar button groups (Zdi/e7, main.js:458827-458880)."
  (:require [ai.chat.state]
            [app.api]
            [clojure.string :as str]
            [board.contextbar.views.controls :as controls]
            [command.registry :as registry]
            [common.button :as button]
            [common.elevated :as elevated]
            [common.fixed-menu :as fixed-menu]
            [common.hover :refer [hoverable]]
            [common.icon :refer [icon]]
            [common.link :refer [link]]
            [common.tooltip :refer [tooltip]]
            [app.pane.views :as pane-views]
            [items.model :as model]
            [items.state :as items]
            [items.state.access]
            [items.state.pinlist :as pinlist]
            [items.state.rename]
            [items.state.tree]
            [items.trash.state]
            [items.url]
            [icon.views :as icon-glyph]
            [items.icon.state :as icon-state]
            [items.icon.views :as icon-views]
            [items.realtime.state :as realtime]
            [items.views.copy-move]
            [items.views.meta :as meta]
            [items.views.titlebar.actions-menu :as actions-menu]
            [items.views.titlebar.state :as state]
            [local.sync-views :as sync-views]
            [navbar.state]
            [navbar.views :as navbar-views]
            [red.content-size]
            [red.platform :as platform]
            [reagent.core :as r]
            [red.keyboard.views :as kb]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

;; ---------------------------------------------------------------------------
;; The bar

(defn- reveal-button
  "Shows the sidebar icon while the sidebar is hidden; the navbar's own toggle
  button sits on top of it. Original: IPe."
  [{:keys [show?]}]
  [:div {:class (cx (css :display :flex :position :relative :overflow :hidden :align-self :center :flex-shrink 0
                         :margin-left "12px" :margin-right "-12px")
                    (when (<sub :navbar.state/animate-navbar?) (css :transition "width .2s"))
                    (if show? (css :width "36px") (css :width 0))
                    (css :height "32px"))}
   [:div {:class (css :display :flex :position :absolute :top 0 :bottom 0 :right "4px")}
    [:f> navbar-views/sidebar-icon {}]]])

(defn bar
  "[bar props & children]. Original: $W.s5."
  [{:keys [class style]} & children]
  [:div {:class (cx (css :user-select :none :touch-action :none :background-color (v :bg-titlebar) :color (v :fg-base)
                         :height "48px" :width "100%" :display :flex)
                    (when-not (contains? style :box-shadow) (css :box-shadow (v :titlebar-shadow)))
                    (css :position :relative :flex-shrink 0)
                    class)
         :style (merge {:transition (when (<sub :navbar.state/animate-navbar?) "padding-left 200ms")
                        ;; The desktop app rounds the corners (sWm).
                        :border-radius (when platform/desktop-app? "6px 6px 0 0")}
                       style)
         :role :banner}
   [:<>
    ;; The original also requires a non-desktop build (cu).
    (when (<sub :app.api/logged-in?)
      [reveal-button {:show? (<sub ::state/show-reveal-btn?)}])
    (into [:div {:class (css :display :flex :align-items :center :flex 1 :min-width 0 :margin-left "12px"
                             :margin-right "8px")}]
          children)]])

(defn right-side
  "The actions on the right of the bar. Original: Mgi."
  [& children]
  (into [:div {:class (css :display :flex :justify-content :flex-end :align-items :center :height "100%" :flex-shrink 0)}]
        children))

(defn- group-separator
  "Original: tWm."
  [{:keys [class style]}]
  [:div {:aria-hidden true
         :class (cx (css :align-self :center :background-color (v :border-base) :height "16px" :width "1px" "us-c72b2fa2")
                    class)
         :style style}])

(defn group
  "A slot in the right side, followed by a separator unless it is empty or
  last. Original: Zdi."
  [& children]
  [:div {:class (cx (css :display :contents) [(css "&:last-child>:last-child" {:display :none})])}
   (into [:div {:class (css :display :contents "us-9750bd04")}] children)
   [group-separator {:class [(css ".us-9750bd04:empty~&" {:display :none})]}]])

(defn group-button
  "A borderless button in its own slot. Original: e7."
  [{:keys [disabled? selected? tooltip ref data-wc shortcut on-click style aria class tooltip-delay]} & children]
  [group
   [common.tooltip/tooltip {:tooltip (when-not selected? tooltip)
                            :shortcut (when-not selected? shortcut)
                            :delay tooltip-delay
                            :alignment :bottom
                            :distance 13}
    (into [button/styled-button {:variant :borderless
                                 :tint :purple
                                 :size :s
                                 :ref ref
                                 :on-click on-click
                                 :data-wc data-wc
                                 :style style
                                 :aria aria
                                 :class (cx (css :padding-inline "10px" :height "38px" :position :relative
                                                 :--fancy-focus-ring-offset -2)
                                            class)
                                 :disabled? disabled?
                                 :selected? selected?}]
          children)]])

;; ---------------------------------------------------------------------------
;; Breadcrumbs

(defn agent-button
  "Opens the agent's panel, while it is closed: a sparkle, \"Open Boards
  Agent\" (defmod-.). With a server, for a workspace's editors whether or
  not the server has AI: the panel then says how to turn it on. In the local
  editions it says that the agent needs a server. Original: rdi."
  []
  (let [server? (app.api/server-mode?)]
    (when (if server?
            (and (<sub :ai.chat.state/available?) (not (<sub :ai.chat.state/open?)))
            (sync-views/enabled?))
      [group-button {:tooltip "Open Boards Agent" :aria {:label "Agent"} :shortcut "defmod-." :data-wc "agent-button"
                     :class "preserve-editor-focus"
                     :on-click #(if server? (flow/dispatch :ai.chat.state/toggle-open) (sync-views/prompt! :ai))}
       [icon {:icon :ask-ai-outline-20}]])))

(defn separator
  "Original: ZBg."
  [{:keys [class separator style]}]
  [:span {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "18px" :font-weight 400 :line-height 1
                          "us-b8feaae0")
                     (css :color (v :border-base) :margin-inline "2px" :flex-shrink 0)
                     class)
          :style style
          :aria-hidden :true}
   (or separator "/")])

(defn- crumb-parent?
  "Whether an ancestor gets a breadcrumb. Original: YBg."
  [item]
  ;; Pinlists (BOb) aren't in the local library; folders are the local
  ;; folder-like (tG) items.
  (contains? #{:section :folder :task :file :trash} (:item-type item)))

(defn- all-caps? [item] (= :section (:item-type item)))

(def ^:private crumb-link-class (css :cursor :pointer :padding-inline "4px"))
(def ^:private crumb-hover-class [(css "&:hover" {:background-color (v :bg-button-secondary-hover)})])

(defn crumb
  "An ancestor's icon and title. Original: aCg."
  [{:keys [title icon class style all-caps? container* container-props]}]
  [(or container* :div)
   (merge container-props
          {:class (cx (if all-caps?
                        (css :text-transform :uppercase :letter-spacing "1.12px" :font-family "Dinsical,system-ui,sans-serif"
                             :font-size "14px" :font-weight 700 :line-height 1 "us-ef4b0ed8")
                        (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1
                             "us-86e79ae0"))
                      (css :align-items :center :border-radius "4px" :color :inherit :display :flex :gap "6px" :height "28px"
                           :white-space :nowrap :line-height "20px")
                      class)
           :style style
           :data-wc "item-crumb"})
   (when (and icon (not all-caps?)) icon)
   [:span {:class (css :overflow :hidden :text-overflow :ellipsis)} title]])

(defn- parent-crumb
  "A link to `parent`. Original: iCg."
  [{:keys [parent class style hover-class tooltip-options tint?]}]
  (let [caps? (all-caps? parent)
        route (<sub :items.url/labeled-route parent)]
    ;; Pinlist titles (BOb), the template library and rich text titles (CBg)
    ;; don't occur locally; sections show their name in capitals, without
    ;; the icon (bCg) that the crumb leaves out for them.
    [common.tooltip/tooltip tooltip-options
     [crumb {:title (if (= :trash (:item-type parent)) "Trash" (meta/display-label parent))
             :icon [meta/item-icon parent (when tint? {:class (css :opacity ".7")})]
             :container* link
             :container-props {:route route}
             :all-caps? caps?
             :class (cx crumb-link-class (css :transition "background-color .1s")
                        (when caps? (css :color (v :fg-subtler)))
                        (or hover-class crumb-hover-class)
                        class)
             :style (merge (when-not caps? {:color (meta/title-color parent (elevated/elevated?))}) style)}]]))

(defn- parent-crumb-and-separator
  "Original: lCg."
  [{:keys [item style] sep :separator}]
  (when (crumb-parent? item)
    ;; Logged-out visitors of a template (kCg) aren't ported: visitors open boards by their
    ;; public access, as guests without the workspace's crumbs.
    [:div {:class (css :align-items :center :display :flex :white-space :nowrap)}
     [:f> parent-crumb {:style style
                    :parent item
                    :tooltip-options {:tooltip "Go to parent"
                                      :shortcut "defmod-escape"
                                      :distance 21
                                      :alignment :bottom
                                      :delay :long}}]
     [separator {:separator sep}]]))

(def ^:private ancestors-button-id
  "Original: nCg."
  (str (gensym "ancestor-info")))

(defn- ancestors-list
  "The further ancestors, as crumbs in a menu. Original: oCg."
  [{:keys [items menu-el- on-mouse-enter on-mouse-leave]}]
  [:div {:ref #(reset! menu-el- %)
         :class (css :border-radius "8px" :overflow-y :auto :padding "8px" :position :relative)
         :on-mouse-enter on-mouse-enter
         :on-mouse-leave on-mouse-leave}
   [elevated/elevated {}
    [:div {:class (css :background-color (v :bg-menu-elevated) :border-color (v :border-base-elevated) :border-width "1px"
                       :border-style :solid :border-radius "6px" :box-shadow (v :shadow-subtle-elevated)
                       :color (v :fg-base-elevated) :padding "8px" :position :relative :width :max-content)
           :role :menu
           :aria-labelledby ancestors-button-id}
     (for [item items]
       ^{:key (:item-id item)}
       [:f> parent-crumb {:parent item
                          :tint? true
                          :class (cx (css :color (v :fg-base-elevated) :padding-right "13px" :padding-left "8px")
                                     (when-not (= item (first items)) (css :margin-top "5px")))
                          :hover-class [(css "&:hover" {:background-color (v :bg-menu-item-elevated-hover)})
                                        (css "&:hover" {:box-shadow "inset 0 0 0 1px var(--border-subtle-elevated)"})]}])]]])

(defn- ancestors-menu
  "A button listing further ancestors, shown on hover. Original: qCg."
  [{:keys [items]}]
  (r/with-let [open? (r/atom false)
               button-el (atom nil)
               menu-el (atom nil)
               timer (atom nil)
               cancel! (fn [] (some-> @timer js/clearTimeout) (reset! timer nil))
               enter! (fn [] (cancel!) (reset! open? true))
               leave! (fn []
                        (cancel!)
                        (reset! timer (js/setTimeout
                                       (fn []
                                         (reset! timer nil)
                                         (when-not (or (some-> @button-el (.matches ":hover"))
                                                       (some-> @menu-el (.matches ":hover")))
                                           (reset! open? false)))
                                       50)))]
    (when (not-empty items)
      [:div {:class (css :align-items :center :display :flex :position :relative)
             :on-mouse-enter enter!
             :on-mouse-leave leave!}
       [:button {:class (cx (css :align-items :center :border-radius "3px" :cursor :pointer
                                 :transition-property "color,background-color,border-color,outline-color,text-decoration-color,fill,stroke"
                                 :transition-duration ".15s" :transition-timing-function "cubic-bezier(.4,0,.2,1)"
                                 "us-1c10d89e us-f0be579f")
                            (css :transition-duration ".1s" :display :flex :height "28px" :justify-content :center :width "31px"
                                 :color (v :fg-base))
                            (when @open? (css :background-color (v :bg-button-secondary-hover))))
                 :aria-expanded @open?
                 :aria-haspopup :menu
                 :id ancestors-button-id
                 :ref #(reset! button-el %)
                 :on-click #(controls/toggle-on-click % open? :hide-on-escape? true)}
        [icon {:icon :ellipsis-1-20 :color :currentColor}]]
       [separator {}]
       (when @open?
         [fixed-menu/fixed-menu {:el- button-el
                                 :align {:x-align :left :x-distance -8 :y-distance -2}
                                 :shrink-to-viewport? true
                                 :style {:width :max-content}}
          [ancestors-list {:items items :menu-el- menu-el :on-mouse-enter enter! :on-mouse-leave leave!}]])])
    (finally (cancel!))))

(defn breadcrumbs
  "Original: wCg/uCg, and vCg for narrow panes: every ancestor goes into the
  menu."
  [{:keys [item]}]
  ;; Embed navigation parents (tCg/Jmd, for embedded public boards) and fetching a missing parent
  ;; (sCg) belong to hosted sharing; every local ancestor is loaded.
  (let [[parent & more :as parents] (filter crumb-parent? (rest (<sub :items.state.tree/item-hierarchy (:item-id item))))
        wide? (not (pane-views/narrower-than? 1000))]
    (if (or platform/mobile? (pane-views/narrower-than? 500))
      [ancestors-menu {:items parents}]
      [:<>
       (if (and (= 1 (count more)) wide?)
         [parent-crumb-and-separator {:item (first more)}]
         [ancestors-menu {:items more}])
       (when parent [parent-crumb-and-separator {:item parent}])])))

;; ---------------------------------------------------------------------------
;; Item icon

(defn- icon-box
  "Original: WBe."
  [{:keys [class style]} & children]
  [:div {:class (cx (css :display :flex :flex-grow 0 :flex-shrink 0 :flex-basis 0 :position :relative :border-radius "4px")
                    class)
         :style style}
   (into [:<>] children)])

(defn- item-icon-glyph
  "Original: $W.hU (with hXd inside)."
  [{:keys [icon-name color size padding class style] :or {size 16 padding 2}}]
  [:span {:class (cx (css :display :flex :flex-shrink 0) class)
          :style (merge {:width (+ size padding padding) :height (+ size padding padding) :padding padding} style)}
   (when icon-name
     [icon-glyph/glyph {:icon-name icon-name :size size :color color
                        :class (css :display :block)}])])

(def ^:private icon-popup-id "Original: RBe." (str (gensym "change-icon")))

(defn- changeable-icon
  "The item icon; opens the icon picker, which a press outside it (or on the
  icon again) or Escape closes. Original: VBe (its picker shown by kQ), which
  starts the picker (lU) on the icon shown, filled, with the item's title as
  its search."
  [{:keys [hover-class class style item-id icon-name default-search]} glyph]
  (r/with-let [open? (r/atom false)
               ;; The latest icon and title, for the command and the click.
               props (atom nil)
               toggle! (fn [e]
                         (when-not @open? (icon-views/reset-picker! @props))
                         (controls/show-popup! e open? icon-popup-id))]
    (reset! props {:icon-name icon-name :default-search default-search})
    [hoverable {}
     [icon-box {:class (cx hover-class class) :style style}
      ;; The command "Change icon..." (HWm), available while the icon is.
      [registry/command {:id :change-icon :title "Change icon..." :icon :icons-20 :category :file :on-invoke-fn toggle!}]
      [tooltip {:tooltip (when-not @open? "Change icon") :alignment :bottom :distance 19}
       [:button {:class (css :cursor :pointer)
                 :aria-expanded @open?
                 :aria-haspopup :menu
                 :data-wc "changeable-item-icon"
                 :on-click toggle!}
        glyph]]
      (when @open? [icon-views/popup {:id icon-popup-id :item-id item-id :on-close #(reset! open? false)}])]]))

(defn item-icon
  "Original: $Be/XBe."
  [{:keys [item enabled?] :or {enabled? true} :as props}]
  (let [enabled? (and enabled? (<sub :items.state.access/can-edit-icon? (:item-id item)))
        icon-name (icon-state/icon-name item)
        glyph [item-icon-glyph (cond-> {:icon-name icon-name
                                        :color (or (:color props) (icon-state/item-color item)) :padding 6}
                                 (:size props) (assoc :size (:size props)))]]
    (if enabled?
      [changeable-icon {:item-id (:item-id item) :style (:style props) :icon-name icon-name
                        :default-search (some-> (model/item-label item) str/lower-case)
                        :hover-class [(css "&:hover" {:background-color (v :bg-button-secondary-hover)})]} glyph]
      [icon-box {:class (:class props) :style (:style props)} glyph])))

;; ---------------------------------------------------------------------------
;; Title

(defn- border-class
  "Original: vBg."
  [compact? border-state]
  (if compact?
    (case border-state
      :hover (css :border-color (v :border-base) :border-width "1.5px" :border-style :solid)
      :renaming (css :border-color (v :fg-accent-purple) :border-width "1.5px" :border-style :solid)
      (css :border-color "#0000" :border-width "1.5px" :border-style :solid))
    (case border-state
      :hover (css :border-color (v :border-base) :border-width "2px" :border-style :solid)
      :renaming (css :border-color (v :fg-accent-purple) :border-width "2px" :border-style :solid)
      (css :border-color "#0000" :border-width "2px" :border-style :solid))))

(defn- untitled? [item] (empty? (model/item-label item)))

(defn- title-class
  "Original: yBg."
  [{:keys [item compact? border-state editing?]}]
  (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0")
      (border-class compact? border-state)
      (css :border-radius "6px" :display :block)
      (if compact? (css :line-height "22px") (css :line-height "24px"))
      (if editing? (css :padding-inline 0) (css :padding-inline "2px"))
      (css :text-align :left)
      (when (untitled? item) (css :color (v :fg-subtlest)))
      [(css "&::placeholder" {:color (v :fg-subtlest)}) (css "&::placeholder" {:opacity 1})]))

(defn- title-style
  "Original: uBg."
  [item]
  (when-not (untitled? item) {:color (meta/title-color item false)}))

(defn- truncating
  "Single-line text that ellipsizes and reports in `truncated?-` (an atom)
  whether it overflows, re-measured on resize. Original: KBg."
  [{:keys [truncated?-]} label]
  (r/with-let [outer (atom nil)
               inner (atom nil)
               measure! (fn []
                          (when (and @outer @inner)
                            (reset! truncated?- (> (.-scrollWidth @inner) (.-offsetWidth @outer)))))]
    (r/after-render measure!)
    (.addEventListener js/window "resize" measure!)
    [:div {:class (css :position :relative :display :block :flex-grow 1 :min-width 0)
           :ref #(reset! outer %)}
     [:span {:class (css :line-height "inherit" :white-space :nowrap :min-width 0 :overflow :hidden
                         :text-overflow :ellipsis :display :block)
             :ref #(reset! inner %)}
      label]]
    (finally (.removeEventListener js/window "resize" measure!))))

(defn- title-button
  "The title; click to rename. Original: MBg."
  [{:keys [disabled? hover-style renaming? item style compact? id]}]
  (r/with-let [hover? (r/atom false)
               truncated?- (r/atom false)]
    (let [can-rename? (and (not disabled?) (<sub :items.state.access/can-rename? (:item-id item)))]
     [:<>
      ;; The "Rename" command, hidden while the title can't be renamed (TBg).
      [registry/command {:id :rename-item :title "Rename" :icon :rename-20 :category :file
                         :hidden? (not can-rename?)
                         :on-invoke-fn #(flow/dispatch :items.state.rename/begin-rename-item item :titlebar)}]
      [tooltip {:tooltip (when can-rename? "Click to rename") :distance 19 :alignment :bottom :delay 1000}
       [(if can-rename? :button :div)
        {:id id
         :style (merge (title-style item) style (when (and can-rename? @hover?) hover-style))
         :class (cx (title-class {:item item :compact? compact?
                                  :border-state (cond renaming? :renaming (and can-rename? @hover?) :hover)})
                    (css :width :fit-content :max-width "100%")
                    (if can-rename? (css :cursor :text) (css :user-select :text)))
         :data-wc "item-name"
         :aria-current :location
         :on-click (when can-rename?
                     (fn [e]
                       (.stopPropagation e)
                       (flow/dispatch :items.state.rename/begin-rename-item item :titlebar)))
         :on-mouse-enter #(reset! hover? true)
         :on-mouse-leave #(reset! hover? false)}
        (let [label (or (not-empty (model/item-label item)) "untitled")]
          (if (and compact? (not can-rename?))
            [truncating {:truncated?- truncated?-} label]
            [:span {:class (cx (css :display :block :overflow :hidden :text-overflow :ellipsis :user-select :none)
                               (when renaming? (css :visibility :hidden))
                               (css :white-space :pre :width "100%"))}
             label]))]]])))

(defn- composing?
  "Whether an IME is composing text. Original: y_a."
  [^js e]
  (let [native (or (.-nativeEvent e) e)]
    (or (.-isComposing native)
        (contains? #{"insertFromComposition" "insertCompositionText" "deleteFromComposition"} (.-inputType native)))))

(defn- rename-input
  "Original: RBg (with NBg, OBg, zBg)."
  [{:keys [id item compact? style]}]
  (r/with-let [focused-el (atom nil)
               restore-focus-to (.-activeElement js/document)
               finished-by-key? (atom false)]
    [:input {:placeholder "untitled"
             :ref (fn [^js el]
                    (when (and el (not= @focused-el el))
                      (.focus el) (.select el) (reset! focused-el el)))
             :on-blur #(flow/dispatch :items.state.rename/finish-rename-item)
             :type :text
             :data-wc "item-name-input"
             :on-paste #(.stopPropagation %)
             :on-cut #(.stopPropagation %)
             :on-copy #(.stopPropagation %)
             :style (merge (title-style item) style)
             :id id
             :class (cx (title-class {:item item :compact? compact? :editing? true})
                        (css :position :absolute :inset-inline 0 :top 0 :outline-style :none :width "100%")
                        (css :appearance :none :background-image :none :background-color "#0000")
                        [(css "&:focus" {:outline-style :none})]
                        (css :text-indent "2px"))
             :spell-check false
             :default-value (model/item-label item)
             :on-input #(flow/dispatch-sync :items.state.rename/rename-item (:item-id item) (.. % -target -value) :quiet)
             ;; Keys stay in the input (board shortcuts don't see them) except
             ;; defmod with S, F, E or J (YAg); Enter and Escape finish by
             ;; blurring, unless an IME is composing (y_a). Original: NBg.
             :on-key-down (fn [^js e]
                            (if (composing? e)
                              (.stopPropagation e)
                              (do (when-not (and (if platform/mac? (.-metaKey e) (.-ctrlKey e))
                                                 (contains? #{"s" "f" "e" "j"} (str/lower-case (.-key e))))
                                    (.stopPropagation e))
                                  (when (contains? #{"Escape" "Enter"} (.-key e))
                                    (reset! finished-by-key? true)
                                    (.blur (.-target e))))))}]
    (finally
      (when (and @finished-by-key? restore-focus-to) (.focus restore-focus-to)))))

(defn title
  "Original: UBg."
  [{:keys [container-style disabled? container-class item shrink?] :as props}]
  (let [can-rename? (and (not disabled?) (<sub :items.state.access/can-rename? (:item-id item)))
        renaming? (and can-rename? (<sub :items.state.rename/renaming-item? (:item-id item) :titlebar))]
    [:div {:class (cx (css :display :flex :position :relative :min-width 0 :margin-left "-2px")
                      (if shrink? (css :flex-shrink 1) (css :flex 1 :width 0))
                      container-class)
           :style container-style
           :draggable renaming?
           :on-drag-start (when renaming? #(.preventDefault %))}
     [:div {:class (css :display :flex :position :relative :min-width 0 :width :fit-content :max-width "100%")}
      [title-button (assoc props :renaming? renaming?)]
      ;; Titles that hold rich text nodes (the editor's pages) use the title editor (pBg);
      ;; the plain input covers the others.
      (when renaming? [rename-input props])]]))

;; ---------------------------------------------------------------------------
;; Item actions menu

(defn- more-button
  "Original: R3h."
  [{:keys [item hover- open- info-open? ref]}]
  (let [active? (or @hover- @open-)]
    [tooltip {:tooltip (when-not (or @open- info-open?) (str (str/capitalize (model/item-type-name item)) " actions"))
              :alignment :bottom
              :distance 19}
     [hoverable {:hover- hover-}
      [:button {:class (css :user-select :none :cursor :pointer :width "28px" :height "28px" :display :flex
                            :justify-content :center :align-items :center :border-radius "4px" :outline-offset "-1px"
                            "us-f8e0cc40 us-0b5f42c2")
                :aria-label "More"
                :data-wc "titlebar-overflow"
                :ref ref
                :aria-expanded @open-
                :on-click (fn [e] (controls/show-popup! e open- actions-menu/actions-menu-id))}
       [:span {:class (cx (if active?
                            (css :background-color (v :bg-button-tertiary-hover))
                            (css :background-color (v :bg-titlebar)))
                          (if active?
                            (css :box-shadow (v :shadow-subtler))
                            (css :box-shadow (v :shadow-subtlest)))
                          (css :border-color (v :border-base) :border-width "1px" :border-style :solid :border-radius "4px")
                          (if active? (css :color (v :fg-accent-purple)) (css :color (v :fg-base)))
                          (css :padding "1px"))}
        [icon {:icon :chevron-down-12 :width 12 :height 12}]]]]]))

(defn- toggle-info!
  "Original: C3h."
  [e info-open- open-]
  (reset! open- false)
  (if @info-open-
    (reset! info-open- false)
    (controls/show-popup! e info-open- actions-menu/info-id)))

(defn- more-menu
  "Original: U3h."
  [{:keys [item info-enabled?] :or {info-enabled? true} :as props}]
  (r/with-let [hover- (r/atom false)
               open- (r/atom false)
               anchor- (atom nil)
               info-open- (r/atom false)
               ;; The submenu a command asked for (Move to…, Copy to…) while the menu opens.
               initial-menu- (atom nil)
               open-with! (fn [menu]
                            (reset! initial-menu- menu)
                            (reset! info-open- false)
                            (controls/show-popup! (js/Event. "click") open- actions-menu/actions-menu-id))
               toggle-info (fn [e] (toggle-info! e info-open- open-))]
    [:div {:class (css :position :relative :display :flex :margin-left "2px")}
     [more-button (assoc props :hover- hover- :open- open- :info-open? @info-open- :ref #(reset! anchor- %))]
     ;; The info command registers for files only (T3h/lhi, RAg).
     (when (and info-enabled? (= :file (:item-type item)))
       [registry/command {:id :file-info :title (str (str/capitalize (model/item-type-name item)) " info")
                          :icon :info-20 :category :file :shortcut actions-menu/info-shortcut
                          :on-invoke-fn #(toggle-info nil)}])
     (when info-enabled? [kb/bindings {actions-menu/info-shortcut #(do (toggle-info nil) true)}])
     ;; The commands Move to… (5h's $5h) and Copy to… (a6h): they open the menu on that picker.
     (when (= :file (:item-type item))
       [:<>
        [registry/command {:id :move-item :title "Move to…" :icon :move-to-20 :category :file
                           :hidden? (not (<sub :items.state.access/can-move? (:item-id item)))
                           :on-invoke-fn #(open-with! {:type :items.views.copy-move/overflow-move})}]
        [registry/command {:id :copy-item :title "Copy to…" :icon :copy-20 :category :file
                           :hidden? (not (<sub :items.state.access/can-copy? (:item-id item)))
                           :on-invoke-fn #(open-with! {:type :items.views.copy-move/overflow-copy})}]])
     (when-not @open- (reset! initial-menu- nil))
     (cond
       ;; A command's picker opens in the middle of the window, not under the chevron.
       (and @open- @initial-menu-)
       [elevated/elevated {}
        [:div {:style {:position :fixed :left "50%" :top "150px" :width "306px" :margin-left "-153px" :z-index 900}}
         ^{:key "actions"} [actions-menu/actions-menu {:id actions-menu/actions-menu-id :item item :active? true
                                                       :initial-menu @initial-menu-
                                                       :close-menu #(reset! open- false)
                                                       :toggle-get-info toggle-info}]]]
       (or @open- @info-open-)
       [fixed-menu/fixed-menu {:el- anchor-
                               :align {:x-align :left :x-distance 5 :y-distance 5}
                               :shrink-to-viewport? true
                               :style {:width :max-content :min-width 250}}
        (if @open-
          ^{:key "actions"} [actions-menu/actions-menu {:id actions-menu/actions-menu-id :item item :active? true
                                                        :close-menu #(reset! open- false)
                                                        :toggle-get-info toggle-info}]
          ^{:key "info"} [actions-menu/info-panel {:item item}])])]))

(defn sync-indicator
  "A turning arrows icon next to the title while changes are being saved for
  more than a second (with a server; the local library saves at once).
  Original: n3h with m3h (the saving state of Yac, delayed by 1 s)."
  []
  (r/with-let [shown? (r/atom false)
               since (atom nil)
               timer (js/setInterval
                      (fn []
                        (if (realtime/saving?)
                          (do (when-not @since (reset! since (js/Date.now)))
                              (when (>= (- (js/Date.now) @since) 1000) (reset! shown? true)))
                          (do (reset! since nil) (reset! shown? false))))
                      200)]
    (when (and @shown? (app.api/server-mode?))
      [tooltip {:tooltip "Saving…" :alignment :bottom :distance 19}
       [:div {:class (css :display :flex :align-items :center :justify-content :center :width "28px" :height "28px"
                          :color (v :fg-subtle) :flex-shrink 0)
              :role :status :aria-label "Saving…" :data-wc "sync-indicator"}
        [icon {:icon :refresh-16 :class "us-5f13f730"}]]])
    (finally (js/clearInterval timer))))

(defn favorite-star
  "The star next to an item's title: it puts the item among the favorites, or
  takes it out. It shows for signed-in users of a server, for items that are
  not in the Trash, and registers the command :toggle-favorite beside it.
  Original: xgi with wgi (the pinlist's add and remove)."
  [{:keys [item]}]
  (let [item-id (:item-id item)]
    (when (<sub :items.state.pinlist/can-favorite? item-id)
      (let [in? (<sub :items.state.pinlist/item-in-favorites? item-id)
            label (str (if in? "Remove from " "Add to ") pinlist/title)
            toggle #(flow/dispatch :items.state.pinlist/toggle-favorite item-id)]
        [:<>
         [registry/command {:id :toggle-favorite :title label :icon (if in? :obj-star-fill-20 :obj-star-outline-20)
                            :category :file :on-invoke-fn toggle}]
         [tooltip {:tooltip label :alignment :bottom :distance 19}
          [:button {:type :button :aria-label label :aria-pressed (boolean in?) :data-wc "favorite-star"
                    :on-click toggle
                    :class (cx (if in? (css :color (v :fg-accent-orange)) (css :color (v :fg-subtlest)))
                               (css :border-radius "4px" :cursor :pointer :width "28px" :height "28px" :padding 0
                                    :display :flex :justify-content :center :align-items :center :flex-shrink 0
                                    :margin-left "2px")
                               [(css "&:hover" {:color (v :fg-accent-orange-hover)})])}
           [icon {:icon (if in? :obj-star-fill-20 :obj-star-outline-20)}]]]]))))

(defn more
  "Original: V3h."
  [{:keys [item] :as props}]
  (when (and (<sub :app.api/logged-in?)
             (or (not (:item-id item)) (not (<sub :items.trash.state/item-or-parent-removed? (:item-id item)))))
    [more-menu props]))

;; ---------------------------------------------------------------------------
;; Titlebar by item type

(defmulti item-type-actions*
  "Actions on the right for an item type. Original: Ngi."
  (fn [{:keys [item]}] (:item-type item)))
(defmethod item-type-actions* :default [_] nil)

(defn empty-titlebar
  "Original: VBg."
  []
  [bar {}
   ;; The log in / sign up buttons (hte) are for visitors, who never get this far: the server
   ;; logs people in before it opens a shared item.
   [:div {:class (css :display :flex :flex-grow 1 :align-items :center :justify-content :flex-end)}]])

(defmulti titlebar*
  "The titlebar for an item, by item type. Original: WBg."
  (fn [{:keys [item]}] (:item-type item)))
(defmethod titlebar* :default [_] [empty-titlebar])

(defn titlebar
  "Original: XBg."
  [item-id]
  (if-let [item (<sub ::items/item item-id)]
    [titlebar* {:item item}]
    [empty-titlebar]))
