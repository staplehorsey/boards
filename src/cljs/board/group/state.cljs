(ns board.group.state
  "Which object an object belongs in: after a move, an object lands in the
  topmost object around it that takes children (a sticky, shape, frame…),
  else in its nearest group. Original: board.group.state (calc-parent-id fHc,
  qEc, eligible-parent? nEc) and board.object.state.upd/sync-parent (hHc).
  TODO(port): hit-testing by outline (the original tests the outlines,
  ADc, not rects), clip rects (pEc), occluding objects (kEc), and the
  per-type rules for links, mind maps, notes, tasks and connectors."
  (:require [uni.core.vindex :as vindex]))

(defmulti auto-group?
  "Whether objects dropped inside this one become its children. Original:
  board.group.model/auto-group? (xJ)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod auto-group? :default [_] false)
(doseq [t [:frame :image :attachment :stack :simple-note :shape :w-shape]]
  (defmethod auto-group? t [_] true))

(defmulti auto-group-drag-only?
  "Whether an object only takes children dragged onto it. Original:
  board.group.model/auto-group-drag-only? (d$e)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod auto-group-drag-only? :default [_] false)
(doseq [t [:mindmap :stack]]
  (defmethod auto-group-drag-only? t [_] true))

(defmulti can-group?
  "Whether an object can be in a group. Original: board.group.model/can-group? (YDf)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod can-group? :default [_] true)
(doseq [t [:note :mindmap :stack :task]]
  (defmethod can-group? t [_] false))

(defn- parent-id [o] (get-in o [:data :parent-object-id]))
(defn- group? [o] (= :group (get-in o [:data :object-type])))

(defn- ancestors-of [items o]
  (take-while some? (rest (iterate #(get items (parent-id %)) o))))

(defn nearest-group-id
  "The closest group `o` is in. Original: object-nearest-group-id (jEc)."
  [items o]
  (:item-id (first (filter group? (ancestors-of items o)))))

(defn absolute-order
  "An object's order within the whole board: its ancestors' orders first, so
  children sit just above their parents. Original: I7b."
  [items o]
  (reduce (fn [key p] (into (conj (vec (get-in p [:data :order])) -2147483648) key))
          (get-in o [:data :order]) (ancestors-of items o)))

(defn- inside?
  "Whether rect `c`, shrunk a little about its center, lies within `p`."
  [{cx :x cy :y cw :width ch :height} {px :x py :y pw :width ph :height}]
  (let [dx (* 0.005 cw) dy (* 0.005 ch)]
    (and (<= px (+ cx dx)) (<= py (+ cy dy))
         (<= (- (+ cx cw) dx) (+ px pw)) (<= (- (+ cy ch) dy) (+ py ph)))))

(defn calc-parent-id
  "The parent `object` belongs in among `items` (the board's objects).
  Original: fHc / qEc."
  [items object]
  (let [r (get-in object [:data :rect])
        group-id (nearest-group-id items object)
        own (:item-id object)
        candidates (for [o (vals items)
                         :let [pr (get-in o [:data :rect])]
                         :when (and (not= own (:item-id o)) (not (:deleted o)) (auto-group? o) pr r
                                    ;; Not one of its own descendants.
                                    (not-any? #(= own (:item-id %)) (ancestors-of items o))
                                    (= group-id (nearest-group-id items o))
                                    (inside? r pr))]
                     o)]
    (or (:item-id (first (sort-by #(absolute-order items %) (comp - vindex/compare-keys) candidates)))
        group-id)))

(defn- keeps-parent?
  "Objects whose parent is part of their structure."
  [o]
  (contains? #{:mindmap :connector :group} (get-in o [:data :object-type])))

(defn reparented
  "The objects of `ids` whose parent changes, with their new parents. With
  :adopt-only? an object only moves into a new parent, never out of its own
  (an object aligned out of its parent keeps it). Original: hHc (connectors
  last).
  TODO(port): the original's update-object (TJ) parent syncing, which
  :adopt-only? stands in for."
  [items ids & {:keys [adopt-only?]}]
  (for [id ids
        :let [o (get items id)]
        :when (and o (not (:deleted o)) (not (keeps-parent? o)))
        :let [p (calc-parent-id items o)]
        :when (and (not= p (parent-id o)) (or p (not adopt-only?)))]
    (if p (assoc-in o [:data :parent-object-id] p) (update o :data dissoc :parent-object-id))))
