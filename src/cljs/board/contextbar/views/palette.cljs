(ns board.contextbar.views.palette
  "The context bar's frame and its per-object-type contents (`options*`), plus
  the controls they share: text size, formatting, block type, link, mention,
  color, author and the duplicate/comment/more buttons.
  Original: options* (f7, main.js:489258) and the components around it."
  (:require [board.contextbar.state]
            [board.contextbar.state.frame :as frame]
            [board.contextbar.views.controls :as c :refer [button divider group wide-divider]]
            [board.input.state]
            [board.object.state.upd :as upd]
            [board.selection.views.multiselect :as multiselect]
            [board.undo.state :as undo]
            [board.simple-note.state]
            [board.text.layout]
            [board.text.state :as text]
            [board.viewport.pan.state]
            [common.icon :refer [icon]]
            [common.tooltip]
            [geom.rect]
            [items.state]
            [red.color]
            [red.react :as react]
            [reagent.core :as r]
            [theme.model]
            [theme.state]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

;; ---------------------------------------------------------------------------
;; Object updates

(defn update-objects!
  "Applies (f object & args) to each of `ids`, then adds an undo checkpoint.
  Original: A5."
  [ids operation f & args]
  (doseq [id ids] (apply flow/dispatch ::upd/update-object-f id f args))
  (flow/dispatch ::undo/reg-checkpoint :operation operation))

(defn- set-autosize-text [o autosize?] (assoc-in o [:data :style :autosize-text?] autosize?))
(defn- set-show-author [o show?] (assoc-in o [:data :style :show-author?] show?))

(defn- set-color
  "Original: SFg."
  [o color text-color?]
  (assoc-in o [:data :style (if text-color? :text-color :color)] color))

;; ---------------------------------------------------------------------------
;; Selection values

(flow/reg-sub ::objects
              (fn [items ids _vk] (into [] (keep items) ids))
              (fn [_ vk] [:items.state/parent-children (:file-id vk)]))

(defn- single-value [xs] (let [x (first xs)] (when (every? #(= x %) (rest xs)) x)))

(defn- selection-value
  "(f object) when all of `ids` agree, else nil. Original: vk over DM."
  [ids vk f]
  (single-value (map f (<sub ::objects ids vk))))

;; ---------------------------------------------------------------------------
;; The frame

(defn- track-rects!
  "Keeps the frame's rects current with the objects' rects. Original: lGg."
  [ids vk]
  (let [last-rects (atom nil)]
    (r/track! (fn []
                (let [objects (<sub ::objects ids vk)
                      rects {:rect (geom.rect/bounding-rect
                                    (map #(<sub ::frame/get-contextbar-alignment-rect % vk) objects))
                             :collision-rects (mapv frame/contextbar-collision-rects objects)}]
                  (when (not= rects @last-rects)
                    (reset! last-rects rects)
                    (flow/dispatch ::frame/set-rects rects)))))))

(defn frame
  "The positioned bar holding `children`. Original: A6 / mGg."
  [{:keys [ids viewport-key aria]} & children]
  (r/with-let [tracker (track-rects! ids viewport-key)
               visible? (r/atom false)
               _ (js/setTimeout #(reset! visible? true) 0)
               observer (js/ResizeObserver.
                         (fn [entries] (flow/dispatch ::frame/set-width (.. (aget entries 0) -contentRect -width))))]
    (let [width (<sub ::frame/width)
          pos (<sub ::frame/contextbar-pos viewport-key)]
      [react/provider {:context c/context :value {:context-bar-pos pos}}
       [:div (merge {:data-wc "contextbar"
                     :class (cx "us-29a0b051 us-af8a5e27 us-6dcb5fee us-3a0e0a1b us-faac27e1 us-702cc24b us-095ad1d2 us-53606eab"
                                (if (and width @visible?) "us-f9dcf407" "us-beeaed4e")
                                (when (<sub :board.viewport.pan.state/quick-pan-mode?) "us-e2682575"))
                     :style {:left (when width (- (:x pos) (js/Math.floor (/ width 2)))) :top (:y pos) :width width}}
                    (when-let [{:keys [role label]} aria] {:role role :aria-label (some-> label name)}))
        (into [:div {:class "us-f24a24a4 us-095ad1d2"
                     :ref (fn [el] (when el (.observe observer el)))}]
              children)]])
    (finally
      (r/dispose! tracker)
      (.disconnect observer))))

;; ---------------------------------------------------------------------------
;; Controls

(defn filter-selection
  "Narrows a multi-object selection by type. Original: P3.
  TODO(port): the filter menu (w4f, :board.contextbar.views.filter-selection)."
  [_ids _vk]
  nil)

(def ^:private text-size-icons
  {:xs :text-xs-20 :s :text-small-20 :m :text-medium-20 :l0 :text-large-20 :l1 :text-xl-20 :l2 :text-xxl-20
   :l3 :text-3xl-20 :l4 :text-4xl-20 :l5 :text-5xl-20 :l6 :text-6xl-20 :l7 :text-7xl-20 :l8 :text-8xl-20})

(defn text-size
  "Smaller / pick / larger text size. Original: P5."
  [ids vk {:keys [autosized? on-autosize size-label] :or {size-label "text size"}}]
  (r/with-let [open? (r/atom false)]
    (let [objects (<sub ::objects ids vk)
          o (first objects)
          size (single-value (map text/font-size objects))
          mixed? (and (not autosized?) (not size))
          smallest? (= size (text/next-text-size o true (text/font-size o)))
          largest? (= size (text/next-text-size o false (text/font-size o)))]
      [:div {:class "us-4bff2973"}
       [group
        [button {:on-click #(flow/dispatch :board.text.state/change-text-size ids true)
                 :icon :minus-20 :first? true :shortcut [c/mod-key c/shift-key "-"]
                 :tooltip (str "Decrease " size-label) :disabled? smallest?}]
        [button (cond-> {:on-click #(c/toggle-on-click % open?) :with-subopts? true
                         :tooltip (when-not @open? (str "Select " size-label))
                         :icon (cond mixed? :text-mixed-40 autosized? :text-auto-40 :else (text-size-icons size))}
                  (or mixed? autosized?) (assoc :width 40))]
        [c/menu {:visible? @open?}
         (when on-autosize
           [c/menu-item {:icon :text-auto-40 :selected? autosized? :on-click on-autosize}])
         (for [s (reverse (text/supported-text-sizes o))]
           ^{:key s}
           [c/menu-item {:icon (text-size-icons s) :selected? (and (not autosized?) (= s size))
                         :on-click #(update-objects! ids :undo/set-font-size
                                                   text/set-font-size s)}])]
        [button {:on-click #(flow/dispatch :board.text.state/change-text-size ids false)
                 :icon :add-20 :last? true :shortcut [c/mod-key c/shift-key "="]
                 :tooltip (str "Increase " size-label) :disabled? largest?}]]])))

(def ^:private more-formatting
  ;; Original: BU / DU / CU for the tags of :board.text.views.format/more-formatting-tags.
  [{:mark :s :icon :text-strikethrough-20 :title "Strikethrough" :shortcut [c/mod-key c/shift-key "X"]}
   {:mark :code :icon :text-code-inline-20 :title "Code" :shortcut [c/mod-key c/shift-key "K"]}
   {:mark :highlight :icon :text-highlight-20 :title "Highlight" :shortcut [c/mod-key c/shift-key "H"]}])

;; TODO(port): text marks on whole objects (:board.text.state/text-style-active?,
;; set-text-style) and in the editor (:editor.selection.state/wrapped?,
;; toggle-wrap-selection); the mark buttons show inactive and do nothing yet.
(defn format-controls
  "Bold, italic and more marks. Original: xKg."
  [_ids _vk]
  (r/with-let [open? (r/atom false)]
    [:div {:class "us-4bff2973"}
     [group
      [button {:icon :text-bold-20 :tooltip "Bold" :shortcut [c/mod-key "B"] :first? true}]
      [button {:icon :text-italic-20 :tooltip "Italic" :shortcut [c/mod-key "I"]}]
      [:<>
       [c/subopts-toggle {:on-click #(c/toggle-on-click % open?)
                          :tooltip (when-not @open? "More formatting options")}]
       [c/menu {:center-on-overflow? true :visible? @open?}
        (for [{:keys [mark] :as f} more-formatting]
          ^{:key mark} [c/check-item (assoc f :selected? false)])]]]]))

(def ^:private block-types
  ;; Original: YMg with e3 (icon) / k3 (title).
  [{:tag :ul :icon :text-list-unordered-20 :title "Bulleted list"}
   {:tag :ol :icon :text-list-ordered-20 :title "Numbered list"}
   {:tag :checklist :icon :text-list-checkbox-20 :title "Checklist"}])

;; TODO(port): applying block tags (VJg / :editor.block-menu.state); the
;; buttons do nothing yet.
(defn block-type
  "The list type toggle and its menu. Original: ZMg."
  [_ids _vk]
  (r/with-let [open? (r/atom false)]
    (let [{:keys [icon title]} (first block-types)]
      [:<>
       [divider]
       [:div {:class "us-4bff2973"}
        [group
         [button {:icon icon :first? true :tooltip title}]
         [c/subopts-toggle {:on-click #(c/toggle-on-click % open?)
                            :tooltip (when-not @open? "More block types")}]]
        (when @open?
          [c/menu {:center-on-overflow? true}
           (for [{:keys [tag icon title]} block-types]
             ^{:key tag} [c/menu-item {:icon icon :title title}])])]])))

;; TODO(port): the link editor (:editor.link.plugin.insert-link.state/open)
;; and mention search (:editor.ref.plugins.search-menu.state/open).
(defn link-button
  "Original: zNg."
  [_id _vk]
  [:div {:class "us-4bff2973"}
   [button {:icon :link-20 :tooltip "Add link" :shortcut [c/mod-key c/shift-key "U"] :with-subopts? true}]])

(defn mention-button
  "Original: CNg."
  [_id _vk]
  [button {:icon :at-mention-20 :tooltip "Mention" :shortcut ["@"]}])

(defn- swatch-fill
  "A sticky note's fill for `color` (the :sticky-fill token, light)."
  [theme color]
  (let [base (theme.model/csscol theme color)]
    (if (theme.model/custom-color? theme color) base (red.color/tint base 0.4))))

(defn- swatch
  [{:keys [theme color selected? on-click fill-fn]}]
  (let [name (:name (theme.model/theme-color theme color))]
    [c/grid-item {:aria-description name :aria-label name :selected? selected? :on-click on-click}
     [:svg {:class "us-e2682575" :width 22 :height 22 :view-box "0 0 22 22"}
      [:circle {:cx 11 :cy 11 :r 10 :fill (fill-fn theme color) :stroke-width (if selected? 2 1)
                :style {:stroke (cond selected? "#fff"
                                      (= color :white) "rgba(0,0,0,.15)"
                                      :else "var(--us-border-subtle-elevated-93bac843)")}}]]]))

(def ^:private color-popup-id (str (gensym "color")))
(def ^:private change-color-tooltip-id (str (gensym "change-color")))

(defn- color-picker*
  [ids vk {:keys [on-change colors fill-fn] :or {fill-fn theme.model/csscol}} open?]
  (let [theme (theme.model/resolve-theme (<sub :theme.state/theme (:file-id vk)))
        active (selection-value ids vk #(get-in % [:data :style :color]))
        below? (< (:y (c/bar-pos)) 125)]
    [:div {:class "us-4bff2973"}
     [button {:aria-label :color :tooltip "Color" :raw-contents? true :width 30 :with-subopts? true
              :on-click #(c/toggle-on-click % open?)}
      [:svg {:class "us-e2682575" :width 18 :height 18 :view-box "0 0 18 18"}
       [:circle {:cx 9 :cy 9 :r 8 :fill (fill-fn theme active) :stroke-width 1
                 :style {:stroke (if (= active :white) "rgba(0,0,0,.15)" "var(--us-border-subtle-elevated-93bac843)")}}]]]
     [c/popover {:id color-popup-id :visible? @open? :arrow-pos (if below? :top :bottom)
                 :class "us-63afd5f5 us-e8150d53 us-6dcb5fee us-bf33847e"
                 :style (if below? {:top "43px"} {:bottom "43px"})}
      [:div {:class "us-4bff2973 us-14d2eb58" :data-tooltip-id change-color-tooltip-id}
       [:div {:class "us-4976c5c0 us-79e5b02a" :style {:grid-template-columns "repeat(4, 0fr)"}}
        (for [color colors]
          ^{:key color}
          [swatch {:theme theme :color color :selected? (= color active) :fill-fn fill-fn
                   :on-click (fn []
                               (update-objects! ids :undo/set-color set-color color false)
                               (when on-change (on-change color)))}])
        [common.tooltip/tooltip {:tooltip "Add custom color" :alignment :top :distance 15}
         [:button {:type :button
                   :class "us-571392bc us-013d0d63 us-089367ae us-095ad1d2 us-18c54492 us-53606eab us-f8e0cc40 us-0b5f42c2 us-776e4857 us-87e7337f"}
          [icon {:icon :add-12 :class "us-7d0a423a us-638377f9" :width 20 :height 20}]]]]]]]))

;; TODO(port): custom colors (the "Add custom color" editor) and the text
;; color variant (:text-color?).
(defn color-picker
  "The color button and palette. Original: q$ / p1f."
  [ids vk opts]
  (r/with-let [open? (r/atom false)]
    [:f> color-picker* ids vk opts open?]))

(defn author-toggle
  "Original: eOg."
  [{:keys [on-change show-author?]}]
  [button {:on-click #(on-change (not show-author?)) :icon :author-20 :active? show-author?
           :tooltip (if show-author? "Hide author" "Show author")}])

;; TODO(port): commenting on an object (eN / J5, :board.comment.*) and the
;; object's existing comment threads.
(defn- comment-buttons
  "Original: nbn."
  [_id _vk]
  [:div {:class "us-095ad1d2 us-70486abe"}
   [wide-divider]
   [button {:icon :comment-outline-20 :aria-label :comment :tooltip "Add comment"
            :shortcut [c/mod-key c/shift-key "M"]}]])

;; TODO(port): the board context menu (Fff, :board.canvas.views.contextmenu/board).
(defn- overflow-menu
  "Original: aJg / Jff."
  [_vk]
  [:div {:class "us-4bff2973 us-095ad1d2" :aria-label "overflow"}
   [button {:icon :ellipsis-1-20 :force-tooltip? true}]])

(defn- duplicate-button
  "Original: $Fg."
  [vk]
  [button {:on-click #(multiselect/start-move! vk % :duplicate? true)
           :aria-label "Duplicate" :icon :copy-20 :tooltip "Duplicate" :shortcut [c/shift-key "Drag"]}])

(defn more-buttons
  "Duplicate, comment and the overflow menu. Original: B6 / pbn (one object)
  and obn (several)."
  [ids vk & {:keys [separator?] :or {separator? true}}]
  (if (= 1 (count ids))
    [:<>
     (when separator? [wide-divider])
     [duplicate-button vk]
     [comment-buttons (first ids) vk]
     [wide-divider]
     [overflow-menu vk]]
    ;; TODO(port): obn's group, sequence-diagram, layout and align buttons (lJg).
    [:<>
     (when separator? [wide-divider])
     [overflow-menu vk]]))

;; ---------------------------------------------------------------------------
;; Shape controls

(defn- has-text? [object] (some (comp seq board.text.layout/block-text val) (get-in object [:data :content])))

(defn text-button
  "Starts editing the object's text. Original: O5."
  [ids vk]
  (let [id (when (= 1 (count ids)) (first ids))
        multiple? (< 1 (count ids))
        editing? (and id (<sub :board.input.state/is-input-object-id? id vk))
        object (when id (first (<sub ::objects ids vk)))]
    [button {:on-click (fn []
                         (flow/dispatch :board.contextbar.state/set-force-suboptions? true)
                         (when (and id (not editing?))
                           (flow/dispatch :board.input.state/set-input-object-id id vk :force? true :autoselect :all)))
             :icon :obj-text-20
             :tooltip (cond (or editing? multiple?) "Text options"
                            (and object (not (has-text? object))) "Add text"
                            :else "Edit text")
             :shortcut (when (and (not editing?) (not multiple?)) ["Enter"])}]))

;; TODO(port): the shape picker menu (TKg) and changing :shape-type.
(defn change-shape-button
  "Original: wbn."
  [_ids]
  (r/with-let [open? (r/atom false)]
    [:div {:class "us-4bff2973"}
     [button {:on-click #(c/toggle-on-click % open?) :icon :shapes-outlined-20 :with-subopts? true
              :tooltip (when-not @open? "Change shape")}]]))

(defn- deco [o] (get-in o [:data :style :deco]))
(defn- no-fill? [o] (boolean (get-in o [:data :style :no-fill?])))

(defn deco-controls
  "Fill / outline / dash, and transparent. Original: lbn (cGg, dGg, fGg, iGg)."
  [ids vk {:keys [on-change]}]
  (let [objects (<sub ::objects ids vk)
        all-deco? (fn [d] (and (seq objects) (every? #(= d (deco %)) objects)))
        no-fill (and (seq objects) (every? no-fill? objects))
        set-deco! (fn [d]
                    (when on-change (on-change :deco d))
                    (update-objects! ids :undo/set-deco assoc-in [:data :style :deco] d))]
    [:div {:class "us-095ad1d2"}
     [group
      [button {:icon :obj-square-fill-20 :tooltip "Fill" :active? (all-deco? :fill) :first? true :on-click #(set-deco! :fill)}]
      [button {:icon (if no-fill :obj-style-solid-20 :obj-style-transparent-20) :tooltip "Outline"
               :active? (all-deco? :outline) :on-click #(set-deco! :outline)}]
      [button {:icon (if no-fill :obj-style-dashed-20 :obj-style-transparent-dashed-20) :tooltip "Dash"
               :active? (all-deco? :dashes) :last? true :on-click #(set-deco! (when-not (all-deco? :dashes) :dashes))}]]
     [button {:icon :obj-fill-transparent-20 :tooltip "Transparent" :active? no-fill
              :class (css :margin "0 5px")
              :on-click (fn []
                          (when on-change (on-change :no-fill? (not no-fill)))
                          (update-objects! ids :undo/toggle-fill assoc-in [:data :style :no-fill?] (not no-fill)))}]]))

;; TODO(port): the icon picker (EJg) and adding icons to shapes.
(defn add-icon-button
  "Original: S0g / EJg."
  [_ids]
  [:div {:class "us-4bff2973"}
   [button {:icon :icons-20 :tooltip "Add icon" :with-subopts? true :data-wc "add-icon-option"}]])

;; TODO(port): rotating objects (:board.object.state.rotate/rotate).
(defn rotate-button
  "Original: bGg."
  [_ids]
  [button {:icon :rotate-right-20 :tooltip "Rotate"}])

;; ---------------------------------------------------------------------------
;; Per-type contents

(defmulti options*
  "The context bar for a context (an object type, :multi or :locked).
  Original: f7."
  (fn [context _ids _vk] context))

(defmethod options* :default [_ _ _] nil)

(defmethod options* :multi [_ ids vk]
  [frame {:ids ids :viewport-key vk}
   [filter-selection ids vk]
   [more-buttons ids vk :separator? false]])

(defmethod options* :simple-note [_ ids vk]
  (let [id (when (= 1 (count ids)) (first ids))]
    [frame {:ids ids :viewport-key vk :aria {:role :toolbar :label :contextbar}}
     [filter-selection ids vk]
     [text-size ids vk {:on-autosize #(update-objects! ids :undo/set-font-size set-autosize-text true)
                        :autosized? (selection-value ids vk #(get-in % [:data :style :autosize-text?] false))}]
     [divider]
     [format-controls ids vk]
     [block-type ids vk]
     (when id [:<> [divider] [link-button id vk] [divider] [mention-button id vk]])
     [wide-divider]
     [color-picker ids vk {:colors board.simple-note.state/colors :fill-fn swatch-fill
                           :on-change #(flow/dispatch :board.simple-note.state/set-last-color-choice %)}]
     [divider]
     [author-toggle {:show-author? (selection-value ids vk #(get-in % [:data :style :show-author?]))
                     :on-change #(update-objects! ids :undo/toggle-author set-show-author %)}]
     [more-buttons ids vk]]))

(defmethod options* :shape [_ ids vk]
  [frame {:ids ids :viewport-key vk :aria {:role :toolbar :label :contextbar}}
   [filter-selection ids vk]
   [text-button ids vk]
   [wide-divider]
   [change-shape-button ids]
   [divider]
   [color-picker ids vk {:colors board.simple-note.state/colors}]
   [divider]
   [deco-controls ids vk {}]
   [divider]
   [add-icon-button ids]
   [divider]
   [rotate-button ids]
   [more-buttons ids vk]])
