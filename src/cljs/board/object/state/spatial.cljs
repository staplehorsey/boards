(ns board.object.state.spatial
  "The spatial index of a board's objects: a grid of the ids of the objects by
  the cells their rects touch, so the objects around a point are found without
  testing every object of the board. It is kept up to date as objects are added,
  moved and removed (board.object.state.transient). Original: the spatial index
  BK of update-object (TJ), with Ndc (an object's rect in it) and Pdc/Odc (adds
  and removals), which the hover queries."
  (:require [board.object.model :as object-model]))

(def ^:private cell-size 256)
(def ^:private max-cells
  "An object that touches more cells than this (a large frame) is not in the grid
  but in every answer."
  64)

(defn- cell [v] (js/Math.floor (/ v cell-size)))

(defn empty-index [] {:cells {} :always #{} :where {}})

(defn- where
  "The cells an object touches, :always for a large one or one without a rect."
  [object]
  (let [{:keys [x y width height] :as r} (if (= :sd-actor (get-in object [:data :object-type]))
                                          (object-model/full-rect object)
                                          (get-in object [:data :rect]))]
    (if (and (map? r) (number? x) (number? y) (number? width) (number? height))
      (let [x0 (cell x) x1 (cell (+ x width)) y0 (cell y) y1 (cell (+ y height))]
        (if (> (* (inc (- x1 x0)) (inc (- y1 y0))) max-cells)
          :always
          (vec (for [i (range x0 (inc x1)) j (range y0 (inc y1))] [i j]))))
      :always)))

(defn- drop-from [index id w]
  (if (= :always w)
    (update index :always disj id)
    (update index :cells (fn [cells]
                           (reduce (fn [cells k]
                                     (let [s (disj (get cells k) id)]
                                       (if (empty? s) (dissoc cells k) (assoc cells k s))))
                                   cells w)))))

(defn remove-id
  "`index` without object `id`."
  [index id]
  (if-let [w (get-in index [:where id])]
    (-> (drop-from index id w) (update :where dissoc id))
    index))

(defn add
  "`index` with `object` in it, in the place of what it had."
  [index {:keys [item-id] :as object}]
  (let [index (or index (empty-index))
        old (get-in index [:where item-id])
        w (where object)]
    (if (= old w)
      index
      (let [index (remove-id index item-id)]
        (-> (if (= :always w)
              (update index :always conj item-id)
              (update index :cells (fn [cells] (reduce (fn [cells k] (update cells k (fnil conj #{}) item-id)) cells w))))
            (assoc-in [:where item-id] w))))))

(defn near
  "The objects of `objects` (id -> object) whose rect reaches within `margin` of
  board point `{:x :y}`, and every object without a usable rect or too large
  for the grid: a superset, the callers test the objects themselves."
  [index objects {:keys [x y]} margin]
  (let [{:keys [cells always]} (or index (empty-index))
        ids (into (set always)
                  (for [i (range (cell (- x margin)) (inc (cell (+ x margin))))
                        j (range (cell (- y margin)) (inc (cell (+ y margin))))
                        id (get cells [i j])]
                    id))]
    (into [] (keep #(get objects %)) ids)))

(defn in-rect
  "The ids of the objects whose cells the rect `r` touches, and every object
  without a usable rect or too large for the grid: a superset, the callers
  test the objects themselves."
  [index {:keys [x y width height]}]
  (let [{:keys [cells always]} (or index (empty-index))]
    (into (set always)
          (for [i (range (cell x) (inc (cell (+ x width))))
                j (range (cell y) (inc (cell (+ y height))))
                id (get cells [i j])]
            id))))
