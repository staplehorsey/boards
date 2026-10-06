(ns board.plan.stack.panel-state
  "The stack panel's state: every card of a stack in a sidebar, the ones past
  the stack's slots too. Original: Jqf (the stack sidebar)."
  (:require [board.group.state :as group]
            [items.state]
            [uni.flow :as flow]))

(flow/reg-sub ::panel ::panel)

(defn close-panel
  "Closes the panel; the stack shows its cards again (show-children, vEc)."
  [db]
  (if-let [stack-id (get-in db [::panel :stack-id])]
    (cond-> (dissoc db ::panel)
      (flow/sub db :items.state/item stack-id) (group/show-children (flow/sub db :items.state/item stack-id)))
    db))

(defn open-panel
  "Opens the panel on a stack; the stack hides its cards on the canvas while
  it lists them (hide-children, uEc)."
  [db stack-id]
  (let [db (close-panel db)]
    (cond-> (assoc db ::panel {:stack-id stack-id})
      (flow/sub db :items.state/item stack-id) (group/hide-children (flow/sub db :items.state/item stack-id)))))
(defn toggle-panel [db stack-id]
  (if (= stack-id (get-in db [::panel :stack-id])) (close-panel db) (open-panel db stack-id)))

(flow/reg-event ::open-panel open-panel)
(flow/reg-event ::close-panel close-panel)
(flow/reg-event ::toggle-panel toggle-panel)

(flow/reg-sub ::panel-cards
              (fn [{:keys [children tasks]} _board-id stack-id _container-id]
                (->> (vals children)
                     (filter #(and (not (:deleted %)) (= stack-id (get-in % [:data :parent-object-id]))
                                   (#{:task :note} (get-in % [:data :object-type]))))
                     ;; Cards by their task items' order, notes (which have no task item) by their own.
                     (sort-by #(if (= :note (get-in % [:data :object-type]))
                                 (or (get-in % [:data :stack-order]) 0)
                                 (or (first (get-in (get tasks (get-in % [:data :task-ref :item-id])) [:data :order])) 0)))
                     vec))
              (fn [board-id _ container-id]
                {:children [:items.state/parent-children board-id]
                 :tasks [:items.state/parent-children container-id]}))

(flow/reg-sub ::open-stack-id
              (fn [panel _] (:stack-id panel))
              (fn [_] [::panel]))
