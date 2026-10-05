(ns items.dnd.state
  "The state of a drag of items. Original: items.dnd.state (xwd, main.js:226074-226090).

      {::drag-state {:dragged [{:id item-id :type item-type}]
                     :origin-pane-id pane-id
                     ... the data of whatever started the drag (the navbar's
                         is under :items.dnd.navitem.state/data)}}"
  (:require [items.state :as items]
            [uni.flow :as flow]))

(flow/reg-sub ::drag-state ::drag-state)

(defn start-drag
  "Starts dragging `item-ids` from `origin-pane-id`, with `data` for the
  one that handles the drag. Original: CJd."
  [db item-ids origin-pane-id data]
  (let [dragged (into [] (keep (fn [id] (when-let [item (items/get-item db id)]
                                          {:id id :type (:item-type item)})))
                      item-ids)]
    (assoc db ::drag-state (assoc data :dragged dragged :origin-pane-id origin-pane-id))))

(defn drag-end
  "Original: DJd."
  [db]
  (dissoc db ::drag-state))

(flow/reg-event ::drag-end drag-end)

(defn update-data
  "Updates the drag state under `data-key`. Original: HJd."
  [db data-key f & args]
  (apply update-in db [::drag-state data-key] f args))

(flow/reg-sub ::origin-pane-id :origin-pane-id [::drag-state])

(flow/reg-sub ::dragged-ids
              ;; The ids of the dragged items whose type is among `types`, in
              ;; the order dragged. Original: EJd.
              (fn [state types]
                (not-empty (into [] (comp (filter (comp types :type)) (map :id)) (:dragged state))))
              (fn [_types] [::drag-state]))
