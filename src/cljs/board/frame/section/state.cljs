(ns board.frame.section.state
  "The section tool. Original: nWg (main.js:472936-472960)."
  (:require [board.input.state :as input]
            [board.movable.state.add :as add]
            [board.object.state.add]
            [board.selection.state :as selection]
            [board.tool.state :as tool]
            [board.object.state.upd :as upd]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :section [k]
  {:key k :type :frame :icon :section-20 :tooltip "Section" :cursor add/crosshair-cursor :no-object-select? true
   :shortcut ["."]})

;; The original also records a :toolbar-item-select usage event (AC); the
;; local app sends usage events nowhere.
(flow/reg-event ::select-section-tool (fn [db & {:as opts}] (add/select-placement-tool db :section opts)))

(defn- top-level
  "The objects without a parent among them. Original: Exb."
  [objects]
  (let [ids (set (map :item-id objects))]
    (remove #(ids (get-in % [:data :parent-object-id])) objects)))

(defn- mindmap-root?
  "Original: HJ."
  [o]
  (or (get-in o [:data :is-root?]) (nil? (get-in o [:data :parent-object-id]))))

(defn- whole-mindmaps
  "The ids of the maps the mind map nodes `nodes` are in: each root and
  everything under it. Original: hof."
  [items nodes]
  (let [roots (set (keep (fn [o]
                           (loop [o o seen #{}]
                             (cond (nil? o) nil
                                   (or (mindmap-root? o) (seen (:item-id o))) (:item-id o)
                                   :else (recur (get items (get-in o [:data :parent-object-id])) (conj seen (:item-id o))))))
                         nodes))
        children (group-by #(get-in % [:data :parent-object-id]) (remove :deleted (vals items)))]
    (loop [out #{} todo (vec roots)]
      (if-let [id (peek todo)]
        (if (out id)
          (recur out (pop todo))
          (recur (conj out id) (into (pop todo) (map :item-id (get children id)))))
        out))))

(defn- select-whole-mindmaps
  "Selected mind map nodes bring their whole maps into the selection.
  Original: Eof."
  [db {:keys [file-id] :as vk}]
  (let [objects (flow/sub db ::selection/selected-objects vk)
        {nodes true others false} (group-by #(= :mindmap (get-in % [:data :object-type])) objects)]
    (if (seq nodes)
      (selection/set-selected-object-ids db vk (concat (whole-mindmaps (get-in db [:items file-id :woc :items]) nodes)
                                                      (map :item-id others)))
      db)))

(defn create-section-from-selection
  "Wraps the selected objects in a new section 24px around them, selects it
  and starts editing its title. Selected mind map nodes bring their whole
  map. Original: Gof."
  [db {:keys [file-id] :as vk}]
  (if-let [{:keys [x y width height]} (flow/sub (select-whole-mindmaps db vk) ::selection/selected-objects-bounds vk)]
    (let [db (select-whole-mindmaps db vk)
          objects (flow/sub db ::selection/selected-objects vk)
          section (-> (add/new-object db {:type :frame} file-id)
                      (assoc-in [:data :rect] {:x (- x 24) :y (- y 24) :width (+ width 48) :height (+ height 48)}))
          id (:item-id section)
          db (reduce (fn [db o] (upd/update-object db (assoc-in o [:data :parent-object-id] id)))
                     (board.object.state.add/add-object db section)
                     (top-level objects))]
      (-> (selection/select-object db vk section)
          (input/set-input-object-id id vk :force? true)))
    db))

(flow/reg-event ::create-section-from-selection create-section-from-selection)
