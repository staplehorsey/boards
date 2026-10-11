(ns team.views.icon
  "A team's icon: its glyph in its color, and, for those who may change the
  team, the picker under it. Original: the team's icon through XBe (ZPi,
  main.js:365770; the icon is the team's `:icon`, default multiple-11, and its
  color `:color`)."
  (:require [clojure.string :as str]
            [common.tooltip :refer [tooltip]]
            [icon.views :as icon-glyph]
            [items.icon.views :as picker]
            [reagent.core :as r]
            [team.state.workspace-teams]
            [uni.core :refer [css cx]]
            [uni.flow :as flow]))

(def default-icon "multiple-11")

(defn team-color [team] (keyword (or (:color team) :silver)))

(defn glyph
  "The icon of `team` at `size`, with `padding` around it."
  [{:keys [team size padding class] :or {size 16 padding 2}}]
  [:span {:class (cx (css :display :flex :flex-shrink 0) class)
          :data-wc "team-icon"
          :style {:width (+ size padding padding) :height (+ size padding padding) :padding padding}}
   [icon-glyph/glyph {:icon-name (or (:icon team) default-icon) :size size :color (team-color team)
                      :class (css :display :block)}]])

(defn changeable
  "The icon of `team` as a button that opens the picker; a choice is kept on
  the team (team.update). Original: XBe with the team's on-icon-change and
  on-color-change."
  [{:keys [team section-id]}]
  (r/with-let [open? (r/atom false)
               team- (atom team)
               toggle! (fn []
                         (when-not @open?
                           (let [team @team-]
                             (picker/reset-picker! {:icon-name (or (:icon team) default-icon)
                                                    :default-search (some-> (:name team) str/lower-case)})))
                         (swap! open? not))]
    (reset! team- team)
    (let [update! (fn [changes] (flow/dispatch :team.state.workspace-teams/update-team (:team-id team) changes))]
      [:div {:class (css :display :flex :flex-grow 0 :flex-shrink 0 :position :relative :border-radius "4px")}
       [tooltip {:tooltip (when-not @open? "Change icon") :alignment :bottom :distance 19}
        [:button {:class (cx (css :cursor :pointer :border-radius "4px")
                             [(css "&:hover" {:background-color (v :bg-button-secondary-hover)})])
                  :aria-expanded @open? :aria-haspopup :menu :data-wc "changeable-team-icon"
                  :on-click toggle!}
         [glyph {:team team :padding 6}]]]
       (when @open?
         [picker/popup {:item-id section-id :on-close #(reset! open? false)
                        :color (team-color team)
                        :on-icon #(update! {:icon %})
                        :on-color #(update! {:color (name %)})}])])))
