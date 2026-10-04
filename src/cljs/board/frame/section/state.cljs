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

(defn create-section-from-selection
  "Wraps the selected objects in a new section 24px around them, selects it
  and starts editing its title. Original: Gof.
  TODO(port): selected mind map nodes bring their whole map (Eof, hof)."
  [db {:keys [file-id] :as vk}]
  (if-let [{:keys [x y width height]} (flow/sub db ::selection/selected-objects-bounds vk)]
    (let [objects (flow/sub db ::selection/selected-objects vk)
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
