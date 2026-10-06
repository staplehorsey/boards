(ns board.wireframe.element.contextbar
  "The context bars of the wireframe components. Original: the f7 methods
  of :w-button (main.js:505822), :w-tag (506884), :w-tabs (506758),
  :w-tooltip (507246), :w-overlay (506252) and :w-pattern (506323)."
  (:require [board.contextbar.views.controls :as c :refer [button divider group wide-divider]]
            [board.text.layout]
            [common.icon :refer [icon]]
            [common.segmented :refer [segmented]]
            [reagent.core :as r]
            [board.contextbar.views.palette :as palette :refer [frame filter-selection text-button text-size
                                                                color-picker more-buttons update-objects!
                                                                selection-value]]
            [board.input.state]
            [clojure.string :as str]
            [board.wireframe.annotation.state :as annotation-state]
            [board.wireframe.element.kit :as kit]
            [uni.core.str-index :as str-index]
            [board.object.state.default-style :as default-style]
            [items.state]
            [items.state.ops :as ops]
            [uni.core :refer [cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- bar
  [ids vk & children]
  (into [frame {:ids ids :viewport-key vk}] children))

(defn- choice-item
  "A menu row with a check mark when it's the current choice. Original: i3
  with :checkable."
  [{:keys [title selected? on-click]}]
  [:div {:class "us-529b313e us-79e5b02a us-1d86bf08 us-089367ae us-095ad1d2 us-18c54492 us-571392bc us-55dfc0f6 us-e2e9a420 us-661be846"
         :on-click on-click
         :on-mouse-down c/prevent-default}
   [:div {:class "us-278008f7 us-5ce2841a us-f24a24a4"}
    (when selected? [icon {:icon :check-2-20 :class (cx "us-697757cf" "us-bf33847e") :width 20 :height 20}])]
   [:div {:class "us-687a0a88 us-9ec04db2 us-4f533e12 us-3cab86ec us-bf33847e us-a29ad855"} title]])

(defn- menu-rule []
  [:div {:class "us-77b15b5f us-5ae4aaf0 us-017adda1 us-f24a24a4 us-e2682575 us-95c9b31d" :data-menu-separator "true"}])

(defn- choice-menu
  "A button titled `label` with the current choice under it, opening a menu
  of `choices` ([value title]) that set `path` (or, with `update-fn`, that
  make (update-fn object value) of each); `extra` follows them in the menu.
  Original: the State, Arrow and similar menus (UQ with a label)."
  [{:keys [ids vk label path default choices extra update-fn]}]
  (r/with-let [open? (r/atom false)]
    (let [current (selection-value ids vk #(get-in % path default))
          titles (into {} choices)]
      [:div {:class "us-4bff2973"}
       [button {:label label :value (titles current "Mixed") :with-subopts? true
                :on-click #(c/toggle-on-click % open?)}]
       (into [c/menu {:visible? @open?}]
             (concat
              (for [[value title] choices]
                ^{:key value}
                [choice-item {:title title :selected? (= value current)
                              :on-click (fn []
                                          (reset! open? false)
                                          (if update-fn
                                            (update-objects! ids :undo/set-wireframe-state update-fn value)
                                            (update-objects! ids :undo/set-wireframe-state assoc-in path value)))}])
              extra))])))

(defn- size-stepper
  "Smaller / pick / larger size. Original: FKg (P5 with the label \"size\")."
  [ids vk]
  [text-size ids vk {:size-label "size"}])

(flow/reg-event ::remember-style
                ;; Original: SU: a style chosen for an annotation or line is kept as
                ;; the board's default for the kind.
                (fn [db ids k v]
                  (reduce (fn [db id]
                            (let [object (items.state/get-item db id)
                                  board-id (:parent-id object)]
                              (-> (ops/update-item db board-id update-in
                                                   [:data :default-style (default-style/style-key object) :style] assoc k v)
                                  (default-style/copy-default-style-to-woc {:file-id board-id}))))
                          db ids)))

(flow/reg-event ::remember-data
                ;; Original: SU for a data key (the annotation number flag): kept as the
                ;; board's default for the kind, or forgotten when `v` is nil.
                (fn [db ids k v]
                  (reduce (fn [db id]
                            (let [object (items.state/get-item db id)
                                  board-id (:parent-id object)
                                  kind (default-style/style-key object)]
                              (-> (ops/update-item db board-id update-in [:data :default-style kind]
                                                   #(if (some? v) (assoc % k v) (dissoc % k)))
                                  (default-style/copy-default-style-to-woc {:file-id board-id}))))
                          db ids)))

(defn- set-style
  "Sets style `k` of `ids`; with `remember?` the board keeps it for the next
  of their kind."
  [ids undo k v & {:keys [remember?]}]
  (when remember? (flow/dispatch ::remember-style ids k v))
  (update-objects! ids undo assoc-in [:data :style k] v))

(defn- deco-group
  "One button for each of `decos`, [deco icon tooltip], the current one
  active. Original: Mhi (cGg, dGg, HKg) and Bki."
  [ids vk default decos & {:keys [remember?]}]
  (let [current (selection-value ids vk #(get-in % [:data :style :deco] default))
        n (count decos)]
    (into [group]
          (map-indexed
           (fn [i [deco icon tooltip]]
             ^{:key deco}
             [button {:icon icon :tooltip tooltip :active? (= deco current)
                      :first? (zero? i) :last? (= i (dec n))
                      :on-click #(set-style ids :undo/set-deco :deco deco :remember? remember?)}])
           decos))))

(defn- default-color
  "The color an object shows when it has none of its own."
  [o]
  (get-in o [:data :style :color] :default))

(def ^:private fill [:fill :obj-square-fill-20 "Fill"])
(def ^:private outline [:outline :obj-style-transparent-20 "Outline"])
(def ^:private link [:underline :link-text-two-tone-20 "Link"])

(defn- add-label-block
  "`object` with an empty label block, sorted before its text. Original: JKg
  (a :title block keyed by the object's id)."
  [object]
  (-> object
      (assoc-in [:data :content (:item-id object)]
                ;; (Before the components' text, whose blocks are all at "12".)
                {:tag :title :idx (str-index/key-between nil "12") :content []})
      (update :data #(merge {:hitboxes nil :ref-item-deps nil} %))))

(defn- toggle-label! [ids vk]
  (let [id (first ids)
        object (first (<sub :board.contextbar.views.palette/objects ids vk))]
    (if-let [[label-id _] (kit/label-entry object)]
      (update-objects! ids :undo/remove-label update-in [:data :content] dissoc label-id)
      (do (update-objects! ids :undo/add-label add-label-block)
          (flow/dispatch :board.input.state/set-input-object-id id vk :force? true :focus-block id)))))

(defn- label-button
  "Adds a label over the component, or takes it off. Original: MKg."
  [ids vk]
  (when (= 1 (count ids))
    (let [has? (some? (kit/label-entry (first (<sub :board.contextbar.views.palette/objects ids vk))))]
      [button {:icon :label-20 :tooltip (if has? "Remove label" "Add label") :active? has?
               :on-click #(toggle-label! ids vk)}])))

(defn- state-menu
  "The State menu: `choices` set [:data :state]. Original: Lhi, Gii, Shi, Fki."
  [ids vk choices & {:keys [default extra]}]
  [choice-menu {:ids ids :vk vk :label "State" :path [:data :state] :default (or default :normal)
                :choices choices :extra extra}])

(def ^:private normal-states
  [[:normal "Normal"] [:focused "Focused"] [:error "Error"] [:disabled "Disabled"]])

(defmethod palette/options* :w-button [_ ids vk]
  [bar ids vk
   [text-button ids vk]
   [divider]
   [size-stepper ids vk]
   [wide-divider]
   [filter-selection ids vk]
   [deco-group ids vk :fill [fill outline link]]
   [divider]
   [color-picker ids vk {}]
   [divider]
   ;; Original: S0g of k_ (505824).
   [palette/add-icon-button ids :show-deco? false
    :default-icons ["search" "play" "shopping-cart" "trash" "chevron-right" "download"]
    :default-search (palette/object-text ids) :default-search-ignore #{"link" "button"}
    :footer [palette/icon-footer ids]]
   [divider]
   [state-menu ids vk [[:normal "Normal"] [:disabled "Disabled"]]]
   [more-buttons ids vk]])

(defmethod palette/options* :w-tag [_ ids vk]
  [bar ids vk
   [text-button ids vk]
   [divider]
   [size-stepper ids vk]
   [wide-divider]
   [filter-selection ids vk]
   [deco-group ids vk :fill [fill outline]]
   [divider]
   [color-picker ids vk {}]
   [divider]
   ;; Original: S0g of I3 (506886).
   [palette/add-icon-button ids :show-deco? false
    :default-search (palette/object-text ids) :default-search-ignore #{"tag"}
    :footer [palette/icon-footer ids]]
   [more-buttons ids vk]])

(defn- editing-text? [ids vk]
  (and (= 1 (count ids)) (<sub :board.input.state/is-input-object-id? (first ids) vk)))

(defmethod palette/options* :w-input [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [text-button ids vk]
   [divider]
   [size-stepper ids vk]
   [wide-divider]
   (when (= 1 (count ids)) [:<> [label-button ids vk] [divider]])
   ;; Original: S0g of o_ (506148).
   [palette/add-icon-button ids :show-deco? false
    :default-icons ["search" "mail" "phone" "user" "link" "lock"]
    :default-search (palette/object-text ids)
    :footer [palette/icon-footer ids]]
   [divider]
   [state-menu ids vk normal-states
    :extra [[menu-rule]
            [choice-item {:title "Placeholder"
                          :selected? (not (selection-value ids vk #(get-in % [:data :filled] false)))
                          :on-click (fn []
                                      (let [filled? (boolean (selection-value ids vk #(get-in % [:data :filled] false)))]
                                        (update-objects! ids :undo/set-wireframe-state assoc-in [:data :filled] (not filled?))))}]]]
   [more-buttons ids vk]])

(defmethod palette/options* :w-dropdown [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [text-button ids vk]
   [divider]
   [size-stepper ids vk]
   [wide-divider]
   (when (= 1 (count ids)) [label-button ids vk])
   (when-not (editing-text? ids vk)
     [:<>
      (when (= 1 (count ids)) [divider])
      [state-menu ids vk normal-states]])
   [more-buttons ids vk]])

(defmethod palette/options* :w-group [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [text-button ids vk]
   [divider]
   [size-stepper ids vk]
   [divider]
   [color-picker ids vk {}]
   (when (= 1 (count ids)) [:<> [wide-divider] [label-button ids vk]])
   [more-buttons ids vk]])

(def ^:private tab-directions
  [[:horizontal :obj-tabs-horz-20 "Horizontal tabs"]
   [:vertical :obj-tabs-vert-20 "Vertical tabs"]])

(defn- direction-group
  "Horizontal / vertical tabs. Original: nki (mki)."
  [ids vk]
  (let [current (selection-value ids vk #(get-in % [:data :direction]))]
    (into [group]
          (map-indexed
           (fn [i [direction icon tooltip]]
             ^{:key direction}
             [button {:icon icon :tooltip tooltip :active? (= direction current)
                      :first? (zero? i) :last? (= i (dec (count tab-directions)))
                      :on-click #(update-objects! ids :undo/set-tabs-direction assoc-in [:data :direction] direction)}])
           tab-directions))))

(defmethod palette/options* :w-tabs [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [text-button ids vk]
   [divider]
   [size-stepper ids vk]
   [wide-divider]
   [direction-group ids vk]
   [divider]
   [color-picker ids vk {:value-fn default-color}]
   [more-buttons ids vk]])

(defmethod palette/options* :w-tooltip [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [text-button ids vk]
   [divider]
   [size-stepper ids vk]
   [wide-divider]
   [color-picker ids vk {:value-fn default-color}]
   [wide-divider]
   [choice-menu {:ids ids :vk vk :label "Arrow" :path [:data :arrow-placement] :default :bottom
                 :choices [[:top "Top"] [:right "Right"] [:bottom "Bottom"] [:left "Left"]]}]
   [more-buttons ids vk]])

(defmethod palette/options* :w-toggle [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [size-stepper ids vk]
   [divider]
   (when (some #(#{:selected :disabled-selected} (get-in % [:data :state] :selected))
               (<sub :board.contextbar.views.palette/objects ids vk))
     [:<>
      [color-picker ids vk {:value-fn default-color}]
      [divider]])
   [state-menu ids vk [[:selected "On"] [:unselected "Off"] [:disabled "Disabled"] [:disabled-selected "Disabled (\uFE0FOn)"]]
    :default :selected]
   [more-buttons ids vk]])

(defmethod palette/options* :w-slider [_ ids vk]
  (let [labelled? (and (= 1 (count ids)) (some? (kit/label-entry (first (<sub :board.contextbar.views.palette/objects ids vk)))))]
    [bar ids vk
     [filter-selection ids vk]
     (when labelled? [:<> [text-button ids vk] [divider]])
     [size-stepper ids vk]
     [divider]
     [color-picker ids vk {:value-fn default-color}]
     (when (= 1 (count ids)) [:<> [divider] [label-button ids vk]])
     [more-buttons ids vk]]))

(defmethod palette/options* :w-overlay [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [color-picker ids vk {:value-fn default-color}]
   [more-buttons ids vk :separator? false]])

(defmethod palette/options* :w-pattern [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [more-buttons ids vk :separator? false]])

(defmethod palette/options* :w-icon [_ ids vk]
  ;; Original: f7 of :w-icon (main.js:507157).
  [bar ids vk
   [filter-selection ids vk]
   [text-size ids vk {}]
   [wide-divider]
   [palette/add-icon-button ids :show-deco? false]
   [divider]
   [color-picker ids vk {}]
   [divider]
   [palette/rotate-button ids vk]
   [more-buttons ids vk]])

(defmethod palette/options* :w-shape [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [:f> palette/change-shape-button ids vk :shapes [:rect :pill :ellipse]]
   [divider]
   [color-picker ids vk {}]
   [divider]
   [palette/deco-controls ids vk {}]
   [divider]
   ;; Original: S0g of D3 (506402).
   [palette/add-icon-button ids :show-deco? false
    :default-icons ["image" "user" "circle-play" "chart-column" "chart-line" "square-plus"]
    :footer [palette/icon-footer ids :hide-placement? true]]
   [more-buttons ids vk]])

(defn- line-style-group
  "Solid / dashed. Original: jVg (dGg and fGg with line icons)."
  [ids vk]
  (let [current (selection-value ids vk #(get-in % [:data :style :deco] :outline))]
    [group
     [button {:icon :line-thin-20 :tooltip "Outline" :active? (= :outline current) :first? true
              :on-click #(set-style ids :undo/set-deco :deco :outline :remember? true)}]
     [button {:icon :line-dashed-20 :tooltip "Dash" :active? (= :dashes current) :last? true
              :on-click #(set-style ids :undo/set-deco :deco (when-not (= :dashes current) :dashes) :remember? true)}]]))

(defmethod palette/options* :w-divider [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [line-style-group ids vk]
   [divider]
   [color-picker ids vk {:value-fn #(get-in % [:data :style :color] :silver)
                         :on-change #(flow/dispatch ::remember-style ids :color %)}]
   [more-buttons ids vk]])

(defn- toggle-button
  [{:keys [ids vk path icon title active-title remember?]}]
  (let [on? (boolean (selection-value ids vk #(get-in % path)))]
    [button {:icon icon :tooltip (if on? (or active-title title) title) :active? on?
             :on-click (fn []
                         (when remember? (flow/dispatch ::remember-style ids (last path) (not on?)))
                         (update-objects! ids :undo/set-wireframe-state assoc-in path (not on?)))}]))

(defn- number-button
  "Numbers the annotation, or takes its number off. Original: pUg."
  [ids vk]
  (let [on? (boolean (selection-value ids vk #(get-in % [:data :annotation-number?])))]
    [button {:icon :annotation-number-20 :tooltip "Show Annotation Number" :active? on?
             :on-click (fn []
                         (if on?
                           (do (flow/dispatch ::remember-data ids :annotation-number? nil)
                               (update-objects! ids :undo/annotation-number
                                                #(-> % (assoc-in [:data :annotation-number?] false)
                                                     (update :data dissoc :annotation-number))))
                           (let [board-id (:parent-id (first (<sub :board.contextbar.views.palette/objects ids vk)))
                                 numbers (zipmap ids (iterate inc (annotation-state/next-number @flow/app-db board-id)))]
                             (flow/dispatch ::remember-data ids :annotation-number? true)
                             (doseq [id ids]
                               (update-objects! [id] :undo/annotation-number
                                                #(-> % (assoc-in [:data :annotation-number?] true)
                                                     (assoc-in [:data :annotation-number] (numbers id))))))))}]))

(defmethod palette/options* :w-annotation [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [text-button ids vk]
   [divider]
   [size-stepper ids vk]
   [wide-divider]
   [number-button ids vk]
   [divider]
   [toggle-button {:ids ids :vk vk :path [:data :style :show-author?] :icon :author-20
                   :title "Show author" :active-title "Hide author" :remember? true}]
   [divider]
   ;; Original: S0g of h0 (490845).
   [palette/add-icon-button ids :show-deco? false
    :default-icons ["thumbs-up" "circle-question-mark" "triangle-alert" "info" "flag"]
    :default-search (palette/object-text ids)
    :footer [palette/icon-footer ids :hide-placement? true]]
   [divider]
   [color-picker ids vk {:value-fn #(get-in % [:data :style :color] :purple)
                         :on-change #(flow/dispatch ::remember-style ids :color %)}]
   [divider]
   [deco-group ids vk :outline [fill outline] :remember? true]
   [more-buttons ids vk]])

(defn- lorem-mode-buttons
  "Lorem ipsum or blocks; the one in use makes new text. Original: Yii (Xii)."
  [ids vk]
  (let [current (selection-value ids vk #(get-in % [:data :mode] :latin))
        modes [[:latin :obj-text-lorem-20 "Lorem Ipsum"] [:block :obj-text-block-20 "Blocks"]]]
    (into [group]
          (map-indexed
           (fn [i [mode icon title]]
             (let [active? (= mode current)]
               ^{:key mode}
               [button {:icon icon :tooltip (str title (when active? " (Regenerate)")) :active? active?
                        :shortcut (when active? ["Enter"])
                        :first? (zero? i) :last? (= i (dec (count modes)))
                        :on-click #(update-objects! ids :undo/set-lorem-mode
                                                    (fn [o]
                                                      (if active?
                                                        (update o :data dissoc :seed)
                                                        (assoc-in o [:data :mode] mode))))}]))
           modes))))

(defn- lorem-text
  "The text a placeholder shows, as a :text object's content: its lines in
  one paragraph. Original: Zii (Rii)."
  [object]
  (let [text (get-in object [:data :text] "")]
    {(random-uuid) {:tag :p :idx (str-index/key-between nil nil)
                    :content (if (str/blank? text) [] [(str/replace text #"\n\n" " ")])}}))

(defn- convert-button
  "Turns the placeholder into text. Original: aji."
  [ids]
  [button {:icon :text-convert-to-text-20 :tooltip "Convert To Text"
           :on-click #(update-objects! ids :undo/convert-to-text
                                       (fn [o]
                                         (-> o
                                             (assoc-in [:data :object-type] :text)
                                             (assoc-in [:data :mode] :latin)
                                             (assoc-in [:data :content] (lorem-text o))
                                             (update :data (fn [d] (merge {:hitboxes nil :ref-item-deps nil} d))))))}])

(defmethod palette/options* :w-lorem [_ ids vk]
  (let [mark-button (fn [mark icon title shortcut]
                      (let [objects (<sub :board.contextbar.views.palette/objects ids vk)
                            active? (palette/mark-active? objects ids vk mark)]
                        [button {:icon icon :tooltip title :shortcut [c/mod-key shortcut] :active? active?
                                 :on-click #(palette/toggle-mark! ids vk mark active?)}]))]
    [bar ids vk
     [filter-selection ids vk]
     [text-size ids vk {}]
     [divider]
     [mark-button :b :text-bold-20 "Bold" "B"]
     [divider]
     [mark-button :i :text-italic-20 "Italic" "I"]
     [divider]
     [palette/alignment-controls ids vk]
     [divider]
     [color-picker ids vk {:value-fn default-color}]
     [divider]
     [lorem-mode-buttons ids vk]
     [divider]
     [convert-button ids]
     [more-buttons ids vk]]))

;; ---------------------------------------------------------------------------
;; While a component's text is edited

(defmethod palette/text-features :w-button [_] #{:text-size :link-mention})
(defmethod palette/text-features :w-tag [_] #{:text-size :link-mention})
(defmethod palette/text-features :w-group [_] #{:text-size :link-mention})
(defmethod palette/text-features :w-tabs [_] #{:text-size :link-mention})
(defmethod palette/text-features :w-input [_] #{:text-size :flat-format})
(defmethod palette/text-features :w-dropdown [_] #{:text-size :flat-format})
(defmethod palette/text-features :w-tooltip [_] #{:text-size :block-types})
(defmethod palette/text-features :w-annotation [_] #{:text-size :block-types})

(def ^:private group-states
  [[:normal "Normal"] [:selected "Selected"] [:indeterminate "Indeterminate"] [:focused "Focused"]
   [:error "Error"] [:disabled "Disabled"] [:disabled-selected "Disabled (\uFE0FS)"]])

(def ^:private tab-states [[:normal "Normal"] [:selected "Selected"] [:disabled "Disabled"]])

(defn- caret-block-id
  "The block the editor's caret is in."
  [ids]
  (some-> (palette/editing-selection ids) :anchor first))

(defn- block-state-menu
  "The State of the option being edited: `choices` set its [:data :content id
  :state]; `exclusive` is a state only one option has at a time (the tab
  that is selected). Original: kdn's state menus (Bii, iki)."
  [ids vk choices exclusive]
  (when-let [block-id (caret-block-id ids)]
    [choice-menu {:ids ids :vk vk :label "State" :default :normal :choices choices
                  :path [:data :content block-id :state]
                  :update-fn (fn [object value]
                               (-> (if (and exclusive (= value exclusive))
                                     (update-in object [:data :content]
                                                (fn [content]
                                                  (into {} (map (fn [[id b]] [id (cond-> b (= exclusive (:state b)) (assoc :state :normal))])) content)))
                                     object)
                                   (assoc-in [:data :content block-id :state] value)))}]))

(defmethod palette/text-extras :w-group [_ ids vk]
  [:<> [divider] [block-state-menu ids vk group-states nil]])

(defn- selected-block-ids
  "The ids of the blocks (tabs) the editor's selection reaches, in order. Original: O8c with rO."
  [ids vk]
  (when-let [{:keys [object-id anchor focus]} (palette/editing-selection ids)]
    (when-let [object (first (<sub :board.contextbar.views.palette/objects [object-id] vk))]
      (let [order (mapv key (sort-by (comp str :idx val) (get-in object [:data :content])))
            [a b] (sort [(.indexOf order (first anchor)) (.indexOf order (first (or focus anchor)))])]
        (when-not (neg? a) (subvec order a (inc b)))))))

(defn- tab-icon-placement
  "Where the tabs' icons are: left, over the text (not for vertical tabs) or right. Original: pki."
  [ids vk]
  (let [vertical? (= :vertical (selection-value ids vk #(get-in % [:data :direction])))
        placement (selection-value ids vk #(get-in % [:data :icon-placement]))
        options (cond-> [{:value :left :icon :obj-icon-left-20 :title "Icon left"}]
                  (not vertical?) (conj {:value :top :icon :obj-icon-center-20 :title "Icon top"})
                  true (conj {:value :right :icon :obj-icon-right-20 :title "Icon right"}))]
    [segmented {:options (for [{:keys [value icon title]} options]
                           {:value value :label [icon {:icon icon}] :props {:aria-label title}})
                :value placement :allow-none? true :variant :primary :tint :purple :size :xs :elevated? true
                :on-change #(update-objects! ids :undo/set-icon-placement assoc-in [:data :icon-placement] %)}]))

(defmethod palette/text-extras :w-tabs [_ ids vk]
  ;; Original: kdn on :w-tabs: the icon of the tab being edited, with its placement menu in the popup.
  (let [block-ids (selected-block-ids ids vk)
        block (some-> (<sub :board.contextbar.views.palette/objects ids vk) first
                      (get-in [:data :content (first block-ids)]))
        text (when block (board.text.layout/block-text block))]
    [:<>
     (when (seq block-ids)
       [:<> [divider]
        [palette/add-icon-button ids :show-deco? false :block-ids block-ids
         :default-search (not-empty text) :default-search-ignore #{"tab"}
         :footer [palette/icon-footer ids :block-ids block-ids :placement-menu-view [tab-icon-placement ids vk]]]])
     [divider] [block-state-menu ids vk tab-states :selected]]))
