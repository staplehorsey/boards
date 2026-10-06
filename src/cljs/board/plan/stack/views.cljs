(ns board.plan.stack.views
  "The stack panel: a sidebar listing every card of a stack, with a plus
  button to add one. Original: the stack sidebar (Jqf).
  TODO(port): the card filter, dragging cards in the list, and the viewport
  making room for it. (The stack hides its cards while the panel is open.)"
  (:require [board.comment.state]
            [board.plan.stack.object :as object]
            [board.plan.stack.panel-state :as state]
            [board.plan.stack.state]
            [board.plan.task.object :as task]
            [common.icon :as icon]
            [file.model :as file]
            [items.state]
            [theme.model]
            [theme.state]
            [uni.flow :as flow :refer [<sub]]))

(defn- mini-card [card theme]
  (let [color (task/card-color card)
        bg (theme.model/csscol (theme.model/resolve-theme theme) color)
        title (or (get-in card [:data :task-ref :title]) "")]
    [:div {:style {:position "relative" :margin-bottom 8 :padding "8px 12px" :height 48 :box-sizing "border-box" :border-radius 3
                   :background bg :color "#FFFFFF" :font-family "Dinsical, system-ui, sans-serif" :font-size 15 :line-height "20px"}}
     [:div title]
     [:div {:style {:position "absolute" :left 12 :bottom 6}} [icon/icon {:icon :bell-16 :color "rgba(255,255,255,0.8)"}]]
     [:div {:style {:position "absolute" :right 8 :top 6}} [icon/icon {:icon :avatar-outline-20 :color "rgba(255,255,255,0.8)"}]]]))

(defn panel [vk]
  (when-let [{:keys [stack-id]} (<sub ::state/panel)]
    (let [board-id (:file-id vk)
          board (<sub :items.state/item board-id)
          container-id (file/task-container-id board)
          stack (<sub :board.comment.state/object board-id stack-id)
          cards (<sub ::state/panel-cards board-id stack-id container-id)
          capacity (:capacity (object/grid stack))
          theme (<sub :theme.state/theme board-id)
          title (->> (get-in stack [:data :content]) vals (mapcat :content) (filter string?) (apply str))]
      (when stack
        [:div {:data-wc "stack-panel" :on-mouse-down #(.stopPropagation %)
               :style {:position "absolute" :top 0 :right 0 :bottom 0 :width 360 :z-index 20 :background "#FFFFFF"
                       :box-shadow "-1px 0 0 rgba(15,23,31,0.08)" :overflow "auto"}}
         [:div {:style {:display "flex" :align-items "center" :height 50 :padding "0 20px" :gap 8
                        :font-family "Dinsical, system-ui, sans-serif" :font-size 16 :font-weight 500}}
          [:button {:type "button" :aria-label "Add card"
                    :on-click #(flow/dispatch :board.plan.stack.state/add-button-clicked vk stack-id)
                    :style {:width 32 :height 32 :border-radius 16 :border "1px solid rgba(15,23,31,0.1)" :background "#FFFFFF" :cursor "pointer"}}
           [icon/icon {:icon :add-20}]]
          [:div {:style {:flex 1}} title]
          [:button {:type "button" :aria-label "Close" :on-click #(flow/dispatch ::state/close-panel)
                    :style {:border 0 :background "transparent" :cursor "pointer"}}
           [icon/icon {:icon :close-20}]]]
         [:div {:style {:padding "12px 20px"}}
          (for [[i card] (map-indexed vector cards)]
            ^{:key (:item-id card)}
            [:<>
             (when (and (= i capacity) (pos? i))
               [:div {:style {:height 2 :margin "2px 0 10px" :background "rgba(15,23,31,0.08)"}}])
             [mini-card card theme]])]]))))
