(ns board.guides.state.spacing
  "Snapping to the spacing between neighbouring objects, and the spacing
  guides. Original: board.guides.state.spacing (Z3c, e4c, n4c, p4c;
  main.js:215323-215502, 446714-446727)."
  (:require [clojure.set]
            [board.guides.model :as model]
            [board.guides.state.toggle]
            [board.object.state.moving :as moving]
            [board.object.state.transient :as transient]
            [board.placeholder.state :as placeholder]
            [board.selection.state :as selection]
            [board.tool.state]
            [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [uni.flow :as flow]))

(flow/reg-sub ::filtered-selected-objects
              ;; Original: Z3c, the placeholder while placing, else the
              ;; selected objects that show guides.
              (fn [db vk]
                (let [object (flow/sub db ::placeholder/visible-placeholder-object-in vk)]
                  (seq (filter model/show-guides?
                               (if (and object (flow/sub db :board.tool.state/active-pri-tool))
                                 [object]
                                 (flow/sub db ::selection/selected-objects vk)))))))

(defn- ancestor-ids [items object]
  (->> (iterate #(get items (get-in % [:data :parent-object-id])) object)
       rest
       (take-while some?)
       (map :item-id)))

(defn- common-parent-id
  "The innermost object holding all of `objects`. Original: zEc
  (board.group.state/common-parent-id)."
  [items objects]
  (let [chains (map #(ancestor-ids items %) objects)
        common (apply clojure.set/intersection (map set chains))]
    (first (filter common (first chains)))))

(defn- moved-bounds
  "The bounds of the objects being moved or placed, where they are now."
  [db objects]
  (or (flow/sub db ::moving/moving-objects-bounds)
      (rect/bounding-rect (keep model/snapping-rect objects))))

(flow/reg-memo-sub ::spacing-candidate-objects
                   ;; Original: e4c.
                   (fn [db {:keys [file-id] :as vk}]
                     [(get-in db [:items file-id :woc :items]) (get-in db [::transient/objects file-id]) (flow/sub db ::filtered-selected-objects vk) (selection/selected-object-ids db vk)
                      (flow/sub db ::moving/moving-objects-bounds) (flow/sub db ::viewport/visible-canvas-rect vk)])
                   (fn [db {:keys [file-id] :as vk}]
                (when-let [objects (flow/sub db ::filtered-selected-objects vk)]
                  (let [;; The objects as drawn: the render copies (a remote move changes them first).
                        items (merge (get-in db [:items file-id :woc :items]) (get-in db [::transient/objects file-id]))
                        selected (selection/selected-object-ids db vk)
                        parent (common-parent-id items objects)
                        candidates (filter (fn [o]
                                             (and (not (:deleted o))
                                                  (not (contains? selected (:item-id o)))
                                                  (= parent (get-in o [:data :parent-object-id]))
                                                  (model/show-guides? o)))
                                           (vals items))]
                    (model/spacing-candidates candidates (moved-bounds db objects)
                                              (flow/sub db ::viewport/visible-canvas-rect vk))))))

(flow/reg-memo-sub ::active-snap-points
                   ;; Original: n4c.
                   (fn [db vk] [(flow/sub db :board.guides.state.toggle/hide-guides?) (flow/sub db ::spacing-candidate-objects vk)])
                   (fn [db vk]
                     (when-not (flow/sub db :board.guides.state.toggle/hide-guides?)
                       (some-> (flow/sub db ::spacing-candidate-objects vk) model/spacing-snap-points seq))))

(flow/reg-sub ::guides
              ;; Original: p4c.
              (fn [db vk]
                (when-let [objects (flow/sub db ::filtered-selected-objects vk)]
                  (seq (model/spacing-guides (flow/sub db ::active-snap-points vk) (moved-bounds db objects))))))
