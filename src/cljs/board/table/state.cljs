(ns board.table.state
  "Tables: placing one (dragging sets how many rows and columns it has),
  making its head and row items when it is added, and deleting them with it.
  Original: the table's new object and add events (Y6h's tool, AKi and the
  :tb-head/:tb-row items; main.js:499900-500000).
  TODO(port): copying and pasting a table (the items are copied with it),
  and the table's own context bar."
  (:require [app.transit :as transit]
            [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.object.state.del :as del]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.placeholder.views :as placeholder-views]
            [board.table.model :as model]
            [board.table.render]
            [board.tool.views :as tool-views]
            [items.state :as items]
            [red.hooks :as hooks]))

(defmethod add/new-object-data :fresh-table [_ _]
  (let [{:keys [cols rows width height]} (model/new-grid 192 80 nil)]
    {:object-type :fresh-table :head-id (random-uuid) :cols cols :rows rows :adding? true
     :rect {:width width :height height} :v 91}))

(doseq [t [:fresh-table]]
  (defmethod tool-views/tool-mouse-move t [db _ vk info] (add-views/update-placeholder-pos db vk info))
  (defmethod tool-views/tool-mouse-leave t [db _ _ _] (add-views/preadd-leave-canvas db))
  (defmethod tool-views/tool-mouse-down t [_ vk e] (add-views/start-placement! vk e)))

;; Dragging out a table makes the rows and columns that fit in it.
(defmethod add-views/on-add-move :fresh-table [object]
  (let [{:keys [width height] :as rect} (get-in object [:data :rect])
        {:keys [cols rows]} (:data object)
        grid (model/new-grid width height {:col-ids (model/ordered-ids cols :x) :row-ids (model/ordered-ids rows :y)})]
    (-> object
        (update :data assoc :cols (:cols grid) :rows (:rows grid))
        (assoc-in [:data :rect] (assoc rect :width (:width grid) :height (:height grid))))))

(defmethod placeholder-views/resize-info-text :fresh-table [object]
  (let [{:keys [cols rows]} (:data object)
        n (fn [k one many] (str (count k) " " (if (= 1 (count k)) one many)))]
    (str (n rows "row" "rows") " x " (n cols "column" "columns"))))

;; The placeholder stops being one being added, and its items are made.
(defmethod placeholder/on-add-placeholder :fresh-table [object db]
  (-> object
      (update :data dissoc :adding?)
      (render/render-object (placeholder/render-context db (:parent-id object)))))

(defmethod placeholder/after-add-placeholder :fresh-table [db object]
  (reduce upd/update-object db (model/new-items object (:parent-id object))))

;; The head and rows go with the table.
(defn- table-items [db {:keys [parent-id] :as table}]
  (let [head-id (get-in table [:data :head-id])]
    (filter #(and (not (:deleted %))
                  (or (= head-id (:item-id %))
                      (and (= :tb-row (:item-type %)) (= head-id (get-in % [:data :head-id])))))
            (vals (items/children db parent-id)))))

(hooks/add-hook :board.object.state.del/on-object-deleted ::table
                (fn [db object & _]
                  (if (= :fresh-table (get-in object [:data :object-type]))
                    (reduce (fn [db item] (upd/update-object db (assoc item :deleted (transit/now))))
                            db (table-items db object))
                    db)))
