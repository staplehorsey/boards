(ns board.plan.task.field-views
  "The custom fields on a task's page: the Status with its options (and Edit
  options, Add option…), and the person fields (Lead, Member). Built from the
  original's views (the \"Status\", \"Edit options\" and \"Add option…\" of the
  task fields; main.js:505646); the offline reference never shows them. They
  show only when the task's container has a field config."
  (:require [clojure.string :as str]
            [account.state.user]
            [common.icon :as icon]
            [icon.state :as icon-state]
            [reagent.core :as r]
            [task.state.fields :as fields]
            [theme.model]
            [workspace.state.get]
            [workspace.state.members]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private label-class "us-86e79ae0 us-68b53c54 us-697757cf us-6c6b3e92 us-25a13ba8 us-d568c145")
(def ^:private chip-class
  "us-978cff86 us-0874e10e us-089367ae us-9d6e4626 chip-86 us-86e79ae0 us-18c54492 us-74dc83da us-854b0364 us-49cc43dd us-68b53c54 us-095ad1d2 us-53606eab us-6c6b3e92 us-9eb61ebb us-5a2febe5")

(defn option-icon
  "The option's icon in its color; a dot in the color while the icon library hasn't loaded."
  [{:keys [color icon]}]
  (let [style (select-keys (icon-state/color-style color false) [:color])
        svg (when icon (<sub :icon.state/rendered icon {:size 16 :deco :fill :color "currentColor"}))]
    (if svg
      [:span {:style (assoc style :display "inline-flex" :flex-shrink 0)} svg]
      [:span {:style (assoc style :display "inline-block" :width 10 :height 10 :border-radius 5 :flex-shrink 0
                            :background "currentColor")}])))

(defn- popover
  "A button (`trigger`, given the toggle) and a menu under it while open; a
  click outside closes it."
  [trigger menu-fn]
  (r/with-let [open? (r/atom false)
               root (atom nil)
               listener (fn [^js e] (when (and @open? @root (not (.contains @root (.-target e)))) (reset! open? false)))
               _ (js/document.addEventListener "mousedown" listener true)]
    [:div {:style {:position "relative"} :ref #(reset! root %)}
     [trigger #(swap! open? not)]
     (when @open?
       [:div {:role "menu" :data-wc "field-menu"
              :style {:position "absolute" :top 40 :left 0 :z-index 5 :min-width 220 :padding 6 :border-radius 6
                      :background "var(--us-bg-menu-elevated-78ed26b8)" :color "var(--us-fg-base-elevated-88b39708)"
                      :box-shadow "0 2px 8px rgba(0,0,0,.3)"}}
        (menu-fn #(reset! open? false))])]
    (finally (js/document.removeEventListener "mousedown" listener true))))

(defn- row [{:keys [on-click aria-label checked? role]} & children]
  (into [:button {:type "button" :role (or role "menuitemradio") :aria-checked (when-not role (boolean checked?)) :aria-label aria-label
                  :on-click on-click
                  :style {:display "flex" :align-items "center" :gap 8 :width "100%" :border 0 :background "none" :color "inherit"
                          :padding "6px 8px" :border-radius 4 :font-size 14 :cursor "pointer" :text-align "left"}}]
        children))

(def ^:private option-colors [:silver :purple :dark-green :green :red :orange :yellow :blue :whimsy-blue :brown])

(defn- next-color [color]
  (let [i (first (keep-indexed #(when (= %2 color) %1) option-colors))]
    (nth option-colors (mod (inc (or i 0)) (count option-colors)))))

(defn- edit-options
  "Edit options: each option renamed in place, its color changed (click the icon) or removed; Add option…."
  [container-id field]
  (r/with-let [draft (r/atom "")]
    [:div {:data-wc "edit-options"}
     (for [{:keys [id label] :as o} (fields/options-of field)]
       ^{:key (str id)}
       [:div {:style {:display "flex" :align-items "center" :gap 6 :padding "2px 4px"}}
        [:button {:type "button" :aria-label (str "Change the color of " (:text label)) :style {:border 0 :background "none" :cursor "pointer"}
                  :on-click #(flow/dispatch ::fields/upsert-select-option container-id (:id field)
                                            {:id id :label {:color (next-color (:color label))}})}
         [option-icon label]]
        [:input {:type "text" :aria-label (str "Option " (:text label)) :default-value (:text label)
                 :on-key-down (fn [^js e] (.stopPropagation e) (when (= "Enter" (.-key e)) (.blur (.-target e))))
                 :on-blur (fn [^js e]
                            (let [t (str/trim (.. e -target -value))]
                              (when (and (seq t) (not= t (:text label)))
                                (flow/dispatch ::fields/upsert-select-option container-id (:id field) {:id id :label {:text t}}))))
                 :style {:flex 1 :border "1px solid rgba(15, 23, 31, 0.12)" :border-radius 3 :padding "2px 6px" :font-size 14
                         :background "transparent" :color "inherit" :min-width 0}}]
        (when (> (count (:options field)) 1)
          [:button {:type "button" :aria-label (str "Remove option " (:text label)) :style {:border 0 :background "none" :cursor "pointer" :color "inherit"}
                    :on-click #(flow/dispatch ::fields/remove-select-option container-id (:id field) id)}
           "×"])])
     [:input {:type "text" :placeholder "Add option…" :aria-label "Add option" :value @draft
              :on-change #(reset! draft (.. % -target -value))
              :on-key-down (fn [^js e]
                             (.stopPropagation e)
                             (when (= "Enter" (.-key e))
                               (.preventDefault e)
                               (flow/dispatch ::fields/add-option container-id (:id field) @draft)
                               (reset! draft "")))
              :style {:margin "4px 4px 2px" :width "calc(100% - 8px)" :box-sizing "border-box" :border "1px solid rgba(15, 23, 31, 0.12)"
                      :border-radius 3 :padding "2px 6px" :font-size 14 :background "transparent" :color "inherit"}}]]))

(defn- status-field [task container-id field]
  (r/with-let [editing? (r/atom false)]
    (let [value (fields/field-value task field)
          current (get-in field [:options value])
          counts (get (<sub :task.state.fields/field-counts container-id) (:id field))]
      [:div {:data-wc "task-field" :data-field (get-in field [:label :text])}
       [:label {:class label-class} (get-in field [:label :text])]
       [:div {:class "us-a7164f45 us-ead932ae"}
        [popover
         (fn [toggle]
           [:button {:type "button" :class chip-class :aria-label (get-in field [:label :text]) :style {:gap 6} :on-click toggle}
            (when current [option-icon (:label current)])
            (or (get-in current [:label :text]) "Set status")])
         (fn [close]
           (if @editing?
             [:div
              [edit-options container-id field]
              [row {:role "menuitem" :on-click #(reset! editing? false)} "Done editing"]]
             [:div
              (for [{:keys [id label]} (fields/options-of field)]
                ^{:key (str id)}
                [row {:checked? (= id value) :aria-label (:text label)
                      :on-click #(do (flow/dispatch ::fields/set-field (:item-id task) (:id field) id) (close))}
                 [option-icon label]
                 [:span {:style {:flex 1}} (:text label)]
                 (when-let [n (get counts id)] [:span {:style {:opacity 0.6 :font-size 12}} n])
                 (when (= id value) [icon/icon {:icon :check-20}])])
              [row {:role "menuitem" :on-click #(reset! editing? true)} "Edit options"]]))]]])))

(defn- person-name [members user-id me]
  (or (get-in members [user-id :name])
      (when (= user-id me) "Local user")
      "Someone"))

(defn- person-field [task container-id field]
  (let [me (<sub :account.state.user/user-id)
        workspace (<sub :workspace.state.get/active-workspace-id)
        members (<sub :workspace.state.members/members workspace)
        ids (fields/people-of task field)
        people (let [others (remove #{me} (keys members))] (into [me] others))]
    [:div {:data-wc "task-field" :data-field (get-in field [:label :text])}
     [:label {:class label-class} (get-in field [:label :text])]
     [:div {:class "us-a7164f45 us-ead932ae"}
      [popover
       (fn [toggle]
         [:button {:type "button" :class chip-class :aria-label (get-in field [:label :text]) :style {:gap 6} :on-click toggle}
          [icon/icon {:icon :avatar-outline-20}]
          (if (seq ids) (str/join ", " (map #(person-name members % me) ids)) "Assign")])
       (fn [close]
         [:div
          (for [u people]
            ^{:key (str u)}
            [row {:checked? (some #{u} ids) :aria-label (person-name members u me)
                  :on-click #(do (flow/dispatch ::fields/toggle-person (:item-id task) container-id (:id field) u)
                                 (when (= :user-select (:type field)) (close)))}
             [icon/icon {:icon :avatar-outline-20}]
             [:span {:style {:flex 1}} (person-name members u me)]
             (when (some #{u} ids) [icon/icon {:icon :check-20}])])])]]]))

(defn status-chip
  "The status of `task` as a small chip (icon and label), nil when its
  container has no status field."
  [task]
  (when-let [config (<sub :task.state.fields/config (:parent-id task))]
    (when-let [field (first (filter #(= :status (:type %)) (vals (:fields config))))]
      (when-let [current (get-in field [:options (fields/field-value task field)])]
        [:span {:data-wc "task-status" :style {:display "inline-flex" :align-items "center" :gap 4 :font-size 13}}
         [option-icon (:label current)]
         (get-in current [:label :text])]))))

(defn fields-block
  "The custom fields of the task, in the config of its container; nothing
  when the container has none."
  [task]
  (let [container-id (:parent-id task)
        config (<sub :task.state.fields/config container-id)]
    (when config
      (into [:<>]
            (for [field (fields/fields-of config)]
              ^{:key (str (:id field))}
              (case (:type field)
                :status [status-field task container-id field]
                (:user-select :user-multi-select) [person-field task container-id field]
                nil))))))
