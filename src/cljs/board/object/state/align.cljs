(ns board.object.state.align
  "Aligning and distributing the selected objects. Original:
  board.object.state.align (I5, sHg, hHg, mHg, lHg; main.js:307053-307167).
  A single object aligns within its parent."
  (:require [board.object.model :as object-model]
            [board.object.state.move :as move]
            [board.selection.state :as selection]
            [board.undo.state :as undo]
            [uni.flow :as flow]))

(def distributions #{:distribute-vert :distribute-horiz :distribute-grid})

(def all-alignments
  "Original: ywm."
  #{:align-left :align-center :align-right :align-v-top :align-v-center :align-v-bottom
    :distribute-horiz :distribute-vert})

(defn allowed-alignments
  "The alignments `object` takes part in, given the `types` of all the
  selected objects: every one, but only distributing vertically for a
  connector (none with a sequence diagram actor), none for a note in a stack
  and for a mind map node that is neither the root nor free. Original: tHg."
  [object types]
  (let [parent (get-in object [:data :parent-object-id])]
    (case (get-in object [:data :object-type])
      :connector (when-not (contains? types :sd-actor) #{:distribute-vert})
      :note (when (nil? parent) all-alignments)
      :mindmap (when (or (get-in object [:data :is-root?]) (nil? parent)) all-alignments)
      all-alignments)))

(defn distribute-grid?
  "Whether the object takes part in the grid distribution: attachments, sticky
  notes and tasks outside stacks. Original: distribute-grid? (vHg)."
  [object]
  (case (get-in object [:data :object-type])
    (:attachment :simple-note) true
    :task (not= :stack (get-in object [:data :group-type]))
    false))

(defn takes-part?
  "Whether `object` is moved by `align` among objects of `types`. Original:
  the filter in I5."
  [object types align]
  (or (contains? (allowed-alignments object types) align)
      (and (distribute-grid? object) (= align :distribute-grid))))

(defn alignment-rect
  "The rect an object is aligned by: with its label or text, an annotation
  by its own. Original: H5."
  [object]
  (if (= :w-annotation (get-in object [:data :object-type]))
    (get-in object [:data :rect])
    (object-model/full-rect object)))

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

(defn- overlap?
  "Whether two rects overlap or touch. Original: nZa."
  [a b]
  (not (or (< (+ (:x a) (:width a)) (:x b)) (< (+ (:x b) (:width b)) (:x a))
           (< (+ (:y a) (:height a)) (:y b)) (< (+ (:y b) (:height b)) (:y a)))))

(defn- rows
  "The rects in rows from the top: a row takes the rects that start no lower
  than the top-most one's y plus the smallest height, ordered by x.
  Original: nHg."
  [rects]
  (when (seq rects)
    (let [limit (+ (apply min (map :y rects)) (apply min (map :height rects)))
          row (sort-by :x (remove #(> (:y %) limit) rects))]
      (cons row (rows (remove (set row) rects))))))

(defn- distribute-grid
  "Lays the rects out in a grid of cells 24 larger than the first row's
  smallest rect, as many columns as fit the bounds' width, each in the first
  cell it fits in without overlapping a placed one. Original: oHg."
  [rects {:keys [min-x max-x min-y]}]
  (let [rows (rows rects)
        first-row (first rows)
        w (+ 24 (apply min (map :width first-row)))
        h (+ 24 (apply min (map :height first-row)))
        columns (max 1 (js/Math.round (/ (- max-x min-x) w)))]
    (first (reduce (fn [[out i placed] r]
                     (let [[i cell] (loop [i i]
                                      (let [cell (assoc r :x (+ min-x (* w (mod i columns)))
                                                        :y (+ min-y (* h (js/Math.floor (/ i columns)))))]
                                        (if (some #(overlap? cell %) placed) (recur (inc i)) [i cell])))]
                       [(conj out cell) (inc i) (conj placed cell)]))
                   [[] 0 []]
                   (apply concat rows)))))

(defn align-selected-objects
  "Aligns (or distributes) the selected objects within their bounds, moving
  each with its children and connectors. Original: I5."
  [db vk align]
  (let [selected (flow/sub db ::selection/selected-objects vk)
        types (set (map #(get-in % [:data :object-type]) selected))
        objects (filter #(takes-part? % types align) selected)
        rects (keep #(some-> (alignment-rect %) (assoc :id (:item-id %))) objects)]
    (if (seq rects)
      (let [parent (when (= 1 (count rects))
                     (get-in db [:items (:file-id vk) :woc :items (get-in (first objects) [:data :parent-object-id])]))
            b (bounds (or (some-> parent alignment-rect vector) rects))
            moved (cond (= :distribute-grid align) (distribute-grid rects b)
                        (distributions align) (distributed rects b align)
                        :else (map #(aligned % b align) rects))
            before (into {} (map (juxt :id identity) rects))
            deltas (into {} (for [r moved
                                  :let [o (before (:id r)) d {:x (- (:x r) (:x o)) :y (- (:y r) (:y o))}]
                                  :when (not= d {:x 0 :y 0})]
                              [(:id r) d]))]
        (-> (move/translate-objects db (:file-id vk) deltas)
            (undo/reg-checkpoint :operation :undo/align-items)))
      db)))

(flow/reg-event ::align-selected-objects align-selected-objects)
