(ns board.contextbar.views.filter-selection
  "The filter selection menu: the selected objects (with their children)
  grouped by type, by shape and by color; a row selects just that group,
  and hovering it marks the group. Original: u4f, o4f, r4f and their tables
  (main.js:286520-286600, 479828-479853)."
  (:require [app.context-menu.views :as context-menu]
            [board.flowchart.tools.state :as shape-tools]
            [board.selection.state]
            [board.simple-note.state]
            [clojure.string :as str]
            [color-mode.state]
            [common.icon :refer [icon]]
            [common.menu :as menu]
            [theme.model]
            [theme.model.token :as token]
            [theme.state]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private type-labels
  "Original: q3f."
  {:mindmap "Mind map" :w-icon "Icon" :task "Card" :freehand "Freehand drawing" :note "Card" :sd-actor "Actor"
   :simple-note "Sticky note" :w-lorem "Block text" :w-pattern "Map" :fresh-table "Table" :ellipse "Oval"
   :stack "Card stack" :sequence-diagram "Sequence diagram" :rect "Rectangle" :w-group "Grouped options"
   :attachment "Attachment"})

(def ^:private type-order
  "Types in menu order. Original: h4m (p4f). (The wireframe elements, DXm,
  follow in the original; none is ported.)"
  [:shape :simple-note :mindmap :connector :text :icon :link :freehand :section :image :note :stack :fresh-table
   :sd-actor :sequence-diagram :rect :rounded-rect :ellipse :w-icon :frame])

(def ^:private type-icons
  "Original: U3f."
  {:connector :connector-elbow-20 :mindmap :obj-mind-map-horz-curvy-20 :w-icon :icons-20 :w-overlay :obj-overlay-20
   :w-button :obj-button-outline-20 :group :obj-group-20 :w-tooltip :obj-tooltip-20 :task :obj-card-outline-20
   :w-divider :divider-solid-20 :rounded-rect :obj-rounded-rectangle-fill-20 :freehand :pen-outline-20
   :section :section-20 :w-slider :obj-slider-20 :w-tag :obj-tag-20 :frame :obj-wireframe-frames-20
   :w-cross :obj-cross-20 :w-tabs :obj-tabs-horz-20 :icon :icons-20 :note :obj-card-outline-20
   :sd-actor :obj-actor-20 :simple-note :obj-sticky-20 :w-input :obj-text-input-short-20 :w-lorem :obj-text-block-20
   :link :link-20 :w-pattern :obj-map-20 :w-dropdown :obj-dropdown-outline-20 :fresh-table :obj-table-20
   :w-toggle :obj-toggle-20 :shape :shapes-outlined-20 :ellipse :obj-circle-fill-20 :stack :obj-stack-20
   :image :image-outline-20 :w-annotation :obj-annotation-20 :sequence-diagram :obj-sequence-diagram-20
   :rect :obj-rectangle-fill-20 :w-group :obj-radio-button-20 :attachment :paperclip-20 :text :obj-text-20})

(def ^:private shape-icons
  "Original: l4f."
  {:left-brace :obj-bracket-20 :trapezoid :obj-trapezoid-20 :triangle :obj-triangle-20
   :rounded-rect :obj-rounded-rectangle-outline-20 :flipped-parallelogram :obj-parallelogram-flipped-20
   :cloud :obj-cloud-20 :flipped-trapezoid :obj-trapezoid-flipped-20 :star :obj-explosion-20
   :parallelogram :obj-parallelogram-20 :hexagon :obj-hexagon-20 :diamond :obj-diamond-20 :cylinder :obj-cylinder-20
   :ellipse :obj-circle-outline-20 :rect :obj-rectangle-outline-20})

(def ^:private shape-labels
  "Original: s4f (bYm)."
  {:rect "Rectangle" :ellipse "Circle" :flipped-parallelogram "Flipped Parallelogram"
   :flipped-trapezoid "Flipped Trapezoid" :left-brace "Brace" :right-brace "Brace"})

(defn- object-type [o] (get-in o [:data :object-type]))

(defn- filter-type
  "Sections apart from frames; wireframe shapes by their shape. Original: s3f."
  [o]
  (cond (and (= :frame (object-type o)) (get-in o [:data :section])) :section
        (= :w-shape (object-type o)) (get-in o [:data :shape-type])
        :else (object-type o)))

(defn- type-label
  "Original: r3f."
  [t]
  (or (type-labels t) (str/capitalize (str/replace (name t) #"^w-" ""))))

(defn- object-color
  "Original: m4f."
  [o]
  (if (= :multicolor (get-in o [:data :style :deco])) :multicolor (get-in o [:data :style :color])))

(defn- group-header
  "Original: r4f."
  [title]
  [:div {:class (css :font-size "11px" :font-weight 700 :color "#9eadba" :letter-spacing ".66px" "us-09d139d1"
                     :padding "12px 14px 6px" :text-transform :uppercase)}
   title])

(defn- group-row
  "Original: o4f."
  [vk label objects icon-el]
  (let [ids (mapv :item-id objects)]
    [menu/menu-item {:class (css :padding-right "4px")
                     :on-mouse-enter #(flow/dispatch :board.selection.state/set-hover-selected-object-ids vk ids :quiet)
                     :on-mouse-leave #(flow/dispatch :board.selection.state/clear-hover-selected-object-ids vk :quiet)
                     :on-click #(flow/dispatch :board.selection.state/set-selected-object-ids vk ids)}
     [:div {:class (css :display :flex :flex-grow 1 :align-items :center :padding "0 2px 0 8px" :height "100%")}
      icon-el
      [:div {:class (css :flex-grow 1 :margin-inline "8px")} label]
      [:div {:class (css :background-color "#fff3" :min-width "20px" :text-align :center :line-height 1
                         :font-size "12px" :padding "4px" :border-radius "20px")}
       (str (count objects))]]]))

(defn- swatch
  "Original: M0f."
  [theme color]
  (let [mode (<sub :color-mode.state/effective-color-mode)]
    [:svg {:width 22 :height 22 :class (css :pointer-events :none) :view-box "0 0 22 22"}
     [:circle {:cx 11 :cy 11 :r 10 :fill (token/token->csscol :bg color theme mode) :stroke-width 1
               :style {:stroke (if (and (= color :white) (not= :dark mode))
                                 "rgba(0,0,0,.15)"
                                 "var(--us-border-subtle-elevated-93bac843)")}}]]))

(defn- index-of [xs x] (or (first (keep-indexed #(when (= x %2) %1) xs)) js/Number.MAX_SAFE_INTEGER))

(defn- filter-menu
  "Original: u4f."
  [{:keys [viewport-key]}]
  (let [vk viewport-key
        objects (<sub :board.selection.state/selected-objects-with-children vk)
        by-type (sort-by (comp #(index-of type-order %) key) (group-by filter-type objects))
        by-shape (sort-by (comp #(get-in shape-tools/tool-info [% :order] js/Number.MAX_SAFE_INTEGER) key)
                          (dissoc (group-by #(when (= :shape (object-type %)) (get-in % [:data :shape-type])) objects)
                                  nil))
        colors (<sub :theme.state/picker-colors-ordered (:file-id vk))
        by-color (sort-by (comp #(if (= :multicolor %) (count colors) (index-of colors %)) key)
                          (dissoc (group-by object-color objects) nil))
        theme (theme.model/resolve-theme (<sub :theme.state/theme (:file-id vk)))]
    [:div {:class (cx (css :scrollbar-width :none :-ms-overflow-style :none "&::-webkit-scrollbar"
                           {:width 0 :display :none} "us-a1de7c0e")
                      (css :overflow-x :hidden) (css :overflow-y :auto))}
     [:div {:class (cx (css :display :flex :flex-direction :column :align-items :center) (css :padding 0 "us-5de6a9a2"))}
      [:div {:class (cx (css :scrollbar-width :none :-ms-overflow-style :none "&::-webkit-scrollbar"
                             {:width 0 :display :none} "us-a1de7c0e")
                        (css :max-height "600px" :width "225px" :display :flex :flex-direction :column))}
       [:div {:class (css :flex-shrink 0 :padding-bottom "6px")}
        (when (seq by-type)
          [:<>
           [group-header "Filter by type"]
           (for [[t os] by-type]
             ^{:key (str "item-" t)} [group-row vk (type-label t) os [icon {:icon (type-icons t)}]])])
        (when (seq by-shape)
          [:<>
           [group-header "Filter by shape"]
           (for [[s os] by-shape]
             ^{:key (str "shape-" s)}
             [group-row vk (str/capitalize (get shape-labels s (name s))) os [icon {:icon (shape-icons s)}]])])
        (when (seq by-color)
          [:<>
           [group-header "Filter by color"]
           (for [[color os] by-color]
             ^{:key (str "color-" color)}
             [group-row vk (if (= color :multicolor) "Multicolor" (:name (theme.model/theme-color theme color))) os
              (if (= color :multicolor)
                [:div {:class (css :width "22px" :height "22px" :display :flex :justify-content :center :align-items :center)}
                 [icon {:icon :swatch-multicolor-20}]]
                [swatch theme color])])])]]]]))

(defmethod context-menu/context-menu* ::filter-selection [{:keys [props]}]
  [filter-menu props])
