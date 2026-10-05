(ns board.group.object.views
  "The entered group's outline and its Exit group button. Original: sLg and
  oAh (main.js:308442-308455, 330241-330280)."
  (:require [board.group.object.state :as group-object]
            [board.selection.state]
            [items.state]
            [board.object.state.moving]
            [board.resize.state]
            [board.viewport.state :as viewport]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- active-group [vk]
  (when-let [id (<sub ::group-object/active-group-id vk)]
    (when-not (or (<sub :board.object.state.moving/moving-objects?)
                  (<sub :board.resize.state/resizing-object?))
      (<sub :items.state/item (:file-id vk) id))))

(defn active-group-rect
  "Original: sLg."
  [vk]
  (when-let [g (active-group vk)]
    [:rect (merge (get-in g [:data :rect])
                  {:fill :none :class (css :stroke (v :active-group-rect)) :stroke-width 1.5
                   :vector-effect :non-scaling-stroke :stroke-linecap :round :stroke-linejoin :round})]))

(defn exit-group-button
  "Original: oAh."
  [vk]
  (when-let [g (active-group vk)]
    (let [{:keys [x y]} (<sub ::viewport/board->viewport-rect vk (get-in g [:data :rect]))]
      ;; (us-661a627a is height: 24px; the last two classes are the
      ;; original's hover rules for the circle.)
      [:button {:class (cx (css :position :absolute :width "24px") "us-661a627a"
                           (css :background-image :none :border-style :none :font :inherit :line-height :inherit :cursor :pointer)
                           "us-b5ca605a us-d78b1ce1")
                :style {:left (- x 32) :top y}
                :type :button
                :aria-label "Exit group"
                :on-click #(flow/dispatch :board.selection.state/select-active-group vk)}
       [:svg {:width 24 :height 24 :view-box "0 0 24 24" :fill :none}
        [:circle {:class "exit-group-hover-circle" :cx 12 :cy 12 :r 12}]
        [:rect {:class (css :fill (v :overlay-button-bg)) :x 7 :y 7 :width 10 :height 10 :rx 2 :ry 2}]
        [:path {:d "M14.25 14.25L10 10M9.75 13V10.25C9.75 9.97386 9.97386 9.75 10.25 9.75H13" :stroke-width 1.5
                :stroke-linecap :round :class (css :stroke (v :overlay-button-fg))}]]])))
