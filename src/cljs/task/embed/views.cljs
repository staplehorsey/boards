(ns task.embed.views
  "A task shown in a doc (an embed block naming a task): a card with a line
  above it, \"Embedded task from\" and the board the task is on, the task's
  title (it opens the task) and its status. Built from the original's views
  (the \"Embedded task from\" line of Ukh and the embedded task cards,
  main.js:322590, 377135, 495140); the offline reference never shows it."
  (:require [board.plan.task.field-views :as field-views]
            [common.icon :as icon]
            [items.model :as model]
            [items.state]
            [items.url]
            [red.router :as router]
            [uni.flow :as flow :refer [<sub]]))

(defn source-line
  "\"Embedded task from\", the icon and name of the board the task is on; a
  task whose board isn't here is just \"Embedded task\". Original: Ukh."
  [task]
  (let [container (<sub :items.state/item (:parent-id task))
        board (when container (<sub :items.state/item (:parent-id container)))]
    [:div {:data-wc "task-embed-from" :style {:display "flex" :align-items "center" :gap 6 :font-size 13 :line-height "20px"
                                              :color "oklch(47% 0.032202 248)"}}
     (if board
       [:<> "Embedded task from"
        [:span {:style {:display "inline-flex" :align-items "center" :gap 4 :color "oklch(33% 0.029558 248)"}}
         [icon/icon {:icon :file-outline-board-20 :width 12 :height 12}]
         (let [t (model/item-label board)] (if (seq t) t "untitled"))]]
       "Embedded task")]))

(defn task-embed
  "The embedded card of `task`."
  [task]
  (let [title (get-in task [:data :title])
        route (<sub :items.url/labeled-route task)]
    [:div {:data-wc "task-embed" :content-editable false :data-task-id (str (:item-id task))
           :style {:width "var(--ideal-text-width)" :margin "0 auto" :box-sizing "border-box" :padding "8px 12px 12px"
                   :border "1px solid oklch(90% 0.01 248)" :border-radius 6 :background "white"}}
     [source-line task]
     [:a {:href (router/path route) :data-wc "task-embed-title"
          :on-click (fn [^js e] (.preventDefault e) (flow/dispatch :red.router/go route))
          :style {:display "block" :margin-top 4 :font-size "var(--page-fs)" :font-weight 600 :color "inherit" :text-decoration "none"}}
      (if (seq title) title "untitled")]
     (when (:deleted task) [:div {:style {:font-size 12 :color "oklch(60% 0.1775 16)"}} "DELETED"])
     (when (get-in task [:data :archived?]) [:div {:style {:font-size 12 :color "oklch(47% 0.032202 248)"}} "ARCHIVED"])
     [:div {:style {:margin-top 6}} [field-views/status-chip task]]]))
