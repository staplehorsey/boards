(ns board.wireframe.element.contextbar
  "The context bars of the wireframe components. Original: the f7 methods
  of :w-button (main.js:505822), :w-tag (506884), :w-tabs (506758),
  :w-tooltip (507246), :w-overlay (506252) and :w-pattern (506323).
  TODO(port): the controls the components' renderers don't follow yet, which
  are left off these bars until they do."
  (:require [board.contextbar.views.controls :as c :refer [button divider group wide-divider]]
            [common.icon :refer [icon]]
            [reagent.core :as r]
            [board.contextbar.views.palette :as palette :refer [frame filter-selection text-button text-size
                                                                color-picker more-buttons update-objects!
                                                                selection-value]]
            [board.input.state]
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
  of `choices` ([value title]) that set `path`; `extra` follows them in the
  menu. Original: the State, Arrow and similar menus (UQ with a label)."
  [{:keys [ids vk label path default choices extra]}]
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
                                          (update-objects! ids :undo/set-wireframe-state assoc-in path value))}])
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
   [palette/add-icon-button ids :show-deco? false]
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
   [palette/add-icon-button ids :show-deco? false]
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
   [palette/add-icon-button ids :show-deco? false]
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
  [bar ids vk
   [filter-selection ids vk]
   [size-stepper ids vk]
   [divider]
   [color-picker ids vk {:value-fn default-color}]
   [more-buttons ids vk]])

(defmethod palette/options* :w-overlay [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [color-picker ids vk {:value-fn default-color}]
   [more-buttons ids vk :separator? false]])

(defmethod palette/options* :w-pattern [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [more-buttons ids vk :separator? false]])

(defmethod palette/options* :w-shape [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [:f> palette/change-shape-button ids vk :shapes [:rect :pill :ellipse]]
   [divider]
   [color-picker ids vk {}]
   [divider]
   [palette/deco-controls ids vk {}]
   [divider]
   [palette/add-icon-button ids]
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

(defmethod palette/options* :w-annotation [_ ids vk]
  [bar ids vk
   [filter-selection ids vk]
   [text-button ids vk]
   [divider]
   [size-stepper ids vk]
   [wide-divider]
   [toggle-button {:ids ids :vk vk :path [:data :style :show-author?] :icon :author-20
                   :title "Show author" :active-title "Hide author" :remember? true}]
   [divider]
   [palette/add-icon-button ids :show-deco? false]
   [divider]
   [color-picker ids vk {:value-fn #(get-in % [:data :style :color] :purple)
                         :on-change #(flow/dispatch ::remember-style ids :color %)}]
   [divider]
   [deco-group ids vk :outline [fill outline] :remember? true]
   [more-buttons ids vk]])
