(ns board.object.state.align
  "Aligning and distributing the selected objects. Original:
  board.object.state.align (I5, sHg, hHg, mHg, lHg; main.js:307053-307167).
  TODO(port): the per-type alignment rects and allowed alignments (H5, tHg),
  aligning a single object inside its parent, and the grid distribution
  (oHg)."
  (:require [board.object.state.move :as move]
            [board.selection.state :as selection]
            [board.undo.state :as undo]
            [uni.flow :as flow]))

(def distributions #{:distribute-vert :distribute-horiz :distribute-grid})

(defn- bounds [rects]
  {:min-x (apply min (map :x rects)) :min-y (apply min (map :y rects))
   :max-x (apply max (map #(+ (:x %) (:width %)) rects)) :max-y (apply max (map #(+ (:y %) (:height %)) rects))})

(defn- aligned
  "Where `r` goes for `align` within `b`. Original: hHg."
  [{:keys [x y width height] :as r} {:keys [min-x min-y max-x max-y]} align]
  (assoc r
         :x (case align :align-left min-x :align-center (- (/ (+ min-x max-x) 2) (/ width 2)) :align-right (- max-x width) x)
         :y (case align :align-v-top min-y :align-v-center (- (/ (+ min-y max-y) 2) (/ height 2))
                  :align-v-bottom (- max-y height) y)))

(defn- distributed
  "Rects spaced evenly between the outermost ones, by x or y. Original: mHg."
  [rects {:keys [min-x min-y max-x max-y]} align]
  (let [n (count rects)
        gap {:width (/ (- max-x min-x (reduce + (map :width rects))) (dec n))
             :height (/ (- max-y min-y (reduce + (map :height rects))) (dec n))}
        k (if (= :distribute-horiz align) :x :y)]
    (first (reduce (fn [[out pos] r]
                     (let [r' (cond-> r
                                (= :distribute-horiz align) (assoc :x (:x pos))
                                (= :distribute-vert align) (assoc :y (:y pos)))]
                       [(conj out r')
                        {:x (+ (:x pos) (:width r') (:width gap)) :y (+ (:y pos) (:height r') (:height gap))}]))
                   [[] {:x min-x :y min-y}]
                   (sort-by k rects)))))

(defn align-selected-objects
  "Aligns (or distributes) the selected objects within their bounds, moving
  each with its children and connectors. Original: I5."
  [db vk align]
  (let [objects (flow/sub db ::selection/selected-objects vk)
        rects (keep #(some-> (get-in % [:data :rect]) (assoc :id (:item-id %))) objects)]
    (if (and (seq rects) (not= :distribute-grid align))
      (let [b (bounds rects)
            moved (if (distributions align) (distributed rects b align) (map #(aligned % b align) rects))
            before (into {} (map (juxt :id identity) rects))
            deltas (into {} (for [r moved
                                  :let [o (before (:id r)) d {:x (- (:x r) (:x o)) :y (- (:y r) (:y o))}]
                                  :when (not= d {:x 0 :y 0})]
                              [(:id r) d]))]
        (-> (move/translate-objects db (:file-id vk) deltas)
            (undo/reg-checkpoint :operation :undo/align-items)))
      db)))

(flow/reg-event ::align-selected-objects align-selected-objects)
