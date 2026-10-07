(ns board.table.state
  "Tables: placing one (dragging sets how many rows and columns it has),
  making its head and row items when it is added, and deleting them with it.
  Original: the table's new object and add events (Y6h's tool, AKi and the
  :tb-head/:tb-row items; main.js:499900-500000).
  Copying and pasting a table copies its items with it, giving the copy a
  head, columns and rows of its own (board.clipboard.state)."
  (:require [app.transit :as transit]
            [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.object.state.del :as del]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.placeholder.views :as placeholder-views]
            [board.table.edit]
            [board.table.style]
            [board.table.model :as model]
            [board.table.render :as render-table]
            [board.tool.views :as tool-views]
            [board.undo.state :as undo]
            [common.table.dims.state]
            [common.table.dims.views]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]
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
  (let [id (:item-id object)]
    (as-> (reduce upd/update-object db (model/new-items object (:parent-id object))) db
      ;; The table mounts: each of its rows is to have its height measured (the row
      ;; is new, SVi), and the table measures its dims when it mounts and for each
      ;; of the two elements its resize observer watches (tWi, W6).
      (reduce #(flow/call-event %1 :common.table.dims.state/schedule-refresh-row-height id %2)
              db (model/ordered-ids (get-in object [:data :rows]) :y))
      (reduce (fn [db _] (flow/call-event db :common.table.dims.views/refresh-dims id)) db (range 3)))))

;; The head and rows go with the table.
(defn- table-items [db {:keys [parent-id] :as table}]
  (let [head-id (get-in table [:data :head-id])]
    (filter #(and (not (:deleted %))
                  (or (= head-id (:item-id %))
                      (and (= :tb-row (:item-type %)) (= head-id (get-in % [:data :head-id])))))
            (vals (items/children db parent-id)))))

(defn add-column
  "Adds a column at the right of table `table-id`."
  [db vk table-id]
  (let [file-id (:file-id vk)
        table (get-in db [:items file-id :woc :items table-id])
        {:keys [head-id cols rect]} (:data table)
        head (get-in db [:items file-id :woc :items head-id])
        col-id (random-uuid)
        last-idx (last (sort (keep :idx (vals (get-in head [:data :cols])))))
        ;; The new column is as wide as the one before it.
        width (or (get-in cols [(last (model/ordered-ids cols :x)) :width]) model/column-width)
        table (-> table
                  (update :data assoc-in [:cols col-id] {:x (+ (:width rect) 2) :width width})
                  (assoc-in [:data :rect :width] (+ (:width rect) width model/gap))
                  (render/render-object (placeholder/render-context db file-id)))
        db (cond-> db
             head (upd/update-object (assoc-in head [:data :cols col-id]
                                               {:idx (str-index/key-between last-idx nil) :width width})))]
    (-> (upd/update-object db table)
        (undo/reg-checkpoint :operation :undo/add-table-column))))

(flow/reg-event ::add-column add-column)

(defn add-row
  "Adds a row at the bottom of table `table-id`."
  [db vk table-id]
  (let [file-id (:file-id vk)
        table (get-in db [:items file-id :woc :items table-id])
        {:keys [head-id rows rect]} (:data table)
        row-id (random-uuid)
        last-idx (last (sort (keep #(some-> (get-in db [:items file-id :woc :items %]) :data :idx) (keys rows))))
        table (-> table
                  (update :data assoc-in [:rows row-id] {:y (:height rect) :height (let [{:keys [py line]} (render-table/cell-metrics table)] (+ (* 2 py) line))})
                  (render/render-object (placeholder/render-context db file-id)))
        row {:item-id row-id :parent-id file-id :item-type :tb-row :access :readwrite :owned? true
             :created (transit/now)
             :data {:head-id head-id :idx (str-index/key-between last-idx nil) :order [1] :v 91}}]
    (-> (upd/update-object db row)
        (upd/update-object table)
        (undo/reg-checkpoint :operation :undo/add-table-row))))

(flow/reg-event ::add-row add-row)

;; A table made wider or narrower keeps its columns' widths in its head.
(hooks/add-hook :board.object.state.upd/did-modify-object-hook ::sync-head
                (fn [db {:keys [parent-id] :as object} & _]
                  (if (= :fresh-table (get-in object [:data :object-type]))
                    (let [{:keys [head-id cols]} (:data object)
                          head (get-in db [:items parent-id :woc :items head-id])
                          widths (into {} (map (fn [[id c]] [id (:width c)])) cols)
                          stored (into {} (map (fn [[id c]] [id (:width c)])) (get-in head [:data :cols]))]
                      (if (and head (not (:adding? (:data object)))
                               (= (set (keys widths)) (set (keys stored))) (not= widths stored))
                        (upd/update-object db (update-in head [:data :cols]
                                                         (fn [hc] (into {} (map (fn [[id c]] [id (assoc c :width (widths id))])) hc))))
                        db))
                    db)))

(hooks/add-hook :board.object.state.del/on-object-deleted ::table
                (fn [db object & _]
                  (if (= :fresh-table (get-in object [:data :object-type]))
                    (reduce (fn [db item] (upd/update-object db (assoc item :deleted (transit/now))))
                            db (table-items db object))
                    db)))

;; ---------------------------------------------------------------------------
;; The board's plugin of the table engine: a column is about to be resized, and
;; has been. Original: board.table.state/on-resize-start (the table before the
;; resize is kept, table-before-resize) and on-resize-finish.

(defn on-resize-start
  "A column of table `id` is taken by its line: the table as it is, to compare with."
  [db id]
  (assoc db ::table-before-resize (items/get-item db id)))

(defn on-resize-finish
  "The column is let go."
  [db _id]
  (dissoc db ::table-before-resize))

(flow/reg-event ::on-resize-start on-resize-start)
(flow/reg-event ::on-resize-finish on-resize-finish)
