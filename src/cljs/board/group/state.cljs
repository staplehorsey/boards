(ns board.group.state
  "Which object an object belongs in: after a move, an object lands in the
  topmost object around it that takes children (a sticky, shape, frame…),
  else in its nearest group. Original: board.group.state (calc-parent-id fHc,
  qEc, eligible-parent? nEc) and board.object.state.upd/sync-parent (hHc).
  Parents that aren't rects take what lies in their outline (ADc).
  Clip rects (pEc) are honoured.
  The per-type rules (the original's methods of auto-group?, occludes-auto-grouping?
  kEc, eligible-parent? nEc, eligible-child? oEc and calc-parent-id fHc) are
  below; a task dropped on a stack and a mind map node dragged as a branch
  find their parents in board.plan.stack.state and board.mindmap.state.move,
  where the original's fHc methods get them from the same moves."
  (:require [board.object.model :refer [connector? frame? group? parent-id]]
            [board.attachment.model :as attachment]
            [board.frame.model :as frame]
            [uni.flow :as flow]
            [board.object.outline :as outline]
            [clojure.set]
            [uni.core.vindex :as vindex]))

(defmulti auto-group?
  "Whether objects dropped inside this one become its children. Original:
  board.group.model/auto-group? (xJ)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod auto-group? :default [_] false)
(doseq [t [:frame :image :mindmap :stack :simple-note :shape :w-shape]]
  (defmethod auto-group? t [_] true))
;; An attachment takes children when it shows a picture or a video, a link when it has
;; a snapshot.
(defmethod auto-group? :attachment [object] (boolean (attachment/media? object)))
(defmethod auto-group? :link [object] (boolean (get-in object [:data :snapshot])))

(defmulti occludes-auto-grouping?
  "Whether the objects under this one can't be auto-grouped into, frames
  aside. Original: board.group.model/occludes-auto-grouping? (kEc)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod occludes-auto-grouping? :default [_] false)
(defmethod occludes-auto-grouping? :w-overlay [_] true)

(defmulti exempt-from-parent-clip?
  "Whether the object draws outside the frame clipping it. Original:
  board.group.model/exempt-from-parent-clip? (aYh)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod exempt-from-parent-clip? :default [_] false)
(defmethod exempt-from-parent-clip? :w-annotation [_] true)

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

(defn- ancestors-of
  "The objects `o` is in, nearest first (a loop, not a lazy chain: it runs for
  every object on every pointer move of a drag)."
  [items o]
  (loop [p (get items (parent-id o)) acc [] n 0]
    (if (and p (< n 100))
      (recur (get items (parent-id p)) (conj acc p) (inc n))
      acc)))

(defn descendant-ids
  "Ids of the live objects nested (at any depth) in the objects `ids` of
  `items`, not counting `ids` themselves."
  [items ids]
  (let [by-parent (group-by parent-id (remove :deleted (vals items)))]
    (loop [todo (vec ids) seen (set ids) out []]
      (if-let [id (peek todo)]
        (let [kids (remove (comp seen :item-id) (get by-parent id))]
          (recur (into (pop todo) (map :item-id kids)) (into seen (map :item-id kids)) (into out (map :item-id kids))))
        out))))

(defn nearest-group-id
  "The closest group `o` is in. Original: object-nearest-group-id (jEc)."
  [items o]
  (:item-id (first (filter group? (ancestors-of items o)))))

(defn- children-clip-rect
  "The rect an object clips its children to. Original:
  board.group.model/children-clip-rect (RMf): a frame's clip rect."
  [o]
  (when (= :frame (get-in o [:data :object-type])) (frame/clip-rect o)))

(defn- intersection [a b]
  (let [x (max (:x a) (:x b)) y (max (:y a) (:y b))]
    {:x x :y y
     :width (max 0 (- (min (+ (:x a) (:width a)) (+ (:x b) (:width b))) x))
     :height (max 0 (- (min (+ (:y a) (:height a)) (+ (:y b) (:height b))) y))}))

(defn object-clip-rect
  "The part of the board where `o` shows: what its ancestors clip it to (nil
  when nothing does). Original: object-clip-rect (pEc)."
  [items o]
  (when-not (exempt-from-parent-clip? o)
    (loop [o o seen #{} acc nil]
      (let [p (get items (parent-id o))]
        (if (and p (not (seen (:item-id p))))
          (let [c (children-clip-rect p)]
            (recur p (conj seen (:item-id p)) (cond (and c acc) (intersection acc c) c c :else acc)))
          acc)))))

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

(defn- rect-of [o] (get-in o [:data :rect]))
(defn- contained?
  "Original: qZa."
  [{cx :x cy :y cw :width ch :height} {px :x py :y pw :width ph :height}]
  (and (>= cx px) (<= (+ cx cw) (+ px pw)) (>= cy py) (<= (+ cy ch) (+ py ph))))

(defn- overlapping?
  "Original: vZa."
  [a b]
  (not (or (> (:x a) (+ (:x b) (:width b))) (< (+ (:x a) (:width a)) (:x b))
           (> (:y a) (+ (:y b) (:height b))) (< (+ (:y a) (:height a)) (:y b)))))

(defn- point-in?
  "Original: Tq."
  [r {:keys [x y]}]
  (and r x (<= (:x r) x (+ (:x r) (:width r))) (<= (:y r) y (+ (:y r) (:height r)))))

(defmulti eligible-parent?
  "Whether `parent` takes `child`. `ctx`: the moving objects' ids
  (:direct-ids), the pointer while moving (:pointer-pos), and whether the
  child is the placeholder (:placeholder?). Original: eligible-parent? (nEc)."
  (fn [parent _child _ctx] (get-in parent [:data :object-type])))

(defmethod eligible-parent? :default [parent child _]
  (and (auto-group? parent)
       (inside? (rect-of child) (rect-of parent))
       ;; A parent that isn't a rect takes what lies in its outline: the
       ;; child's (a little smaller) overlaps it and its center lies in it
       ;; (the original tests the line from the child's center to the
       ;; parent's against the outline too). Original: nEc (ADc, Kqb).
       (or (not (outline/curved? parent))
           (let [cr (rect-of child) pr (rect-of parent)
                 center (fn [{:keys [x y width height]}] {:x (+ x (/ width 2)) :y (+ y (/ height 2))})
                 shrunk (let [k 0.005] (-> cr (update :x + (* k (:width cr))) (update :y + (* k (:height cr)))
                                           (update :width * 0.99) (update :height * 0.99)))
                 pout (outline/outline parent)
                 cout (if (outline/curved? child) (outline/outline child) (outline/outline (assoc-in child [:data :rect] shrunk)))]
             (and (outline/overlap? cout pout)
                  (.contains ^js pout (clj->js (center cr))))))))

(defmulti eligible-child?
  "Whether `child` may go in `parent`, by the child's type. Original:
  eligible-child? (oEc, called with the child first)."
  (fn [child _parent] (get-in child [:data :object-type])))

(defmethod eligible-child? :default [child parent]
  (or (not= (rect-of child) (rect-of parent)) (frame? parent)))
;; Frames and mind map nodes go in frames only, a freehand drawing in what holds it.
(defmethod eligible-child? :frame [child parent]
  (and (frame? parent) (not= (rect-of child) (rect-of parent))))
(defmethod eligible-child? :mindmap [_ parent] (frame? parent))
(defmethod eligible-child? :freehand [child parent] (contained? (rect-of child) (rect-of parent)))
;; A note goes in a stack.
(defmethod eligible-child? :note [_ parent] (= :stack (get-in parent [:data :object-type])))

;; A frame takes what lies within its clip rect (a device's screen); an
;; object dragged by the pointer joins the frame the pointer is over, and
;; stays in its frame while the pointer is off it.
(defmethod eligible-parent? :frame [parent child {:keys [direct-ids pointer-pos placeholder?]}]
  (let [d (or (frame/clip-rect parent) (rect-of parent))
        g (rect-of child)
        direct-ids (or direct-ids #{})
        parent-moving? (contains? direct-ids (:item-id parent))
        child-moving? (contains? direct-ids (:item-id child))
        child-in-parent? (= (parent-id child) (:item-id parent))]
    (cond
      (frame? child) (and (not= (parent-id parent) (:item-id child)) (contained? g d))
      (or (and (connector? child) (not child-moving?)) placeholder?) (contained? g d)
      (and child-moving? (not parent-moving?))
      (if pointer-pos
        (or (point-in? d pointer-pos) (and child-in-parent? (not (point-in? g pointer-pos))))
        (overlapping? g d))
      :else (or (contained? g d) child-in-parent?))))

(def ^:private cell-size 512)

(defn candidate-index
  "A grid of the objects that take children (and are not deleted), by the
  cells their rects touch, so finding the ones around a rect does not scan
  the board. Pass it to calc-parent-id as :index when asking for many
  objects of one board (the original's spatial index query)."
  [items]
  (reduce (fn [cells o]
            (let [{:keys [x y width height]} (get-in o [:data :rect])]
              (if (and (number? x) (not (:deleted o)) (or (auto-group? o) (occludes-auto-grouping? o)))
                (reduce (fn [cells cell] (update cells cell (fnil conj []) o))
                        cells
                        (for [i (range (js/Math.floor (/ x cell-size)) (inc (js/Math.floor (/ (+ x width) cell-size))))
                              j (range (js/Math.floor (/ y cell-size)) (inc (js/Math.floor (/ (+ y height) cell-size))))]
                          [i j]))
                cells)))
          {} (vals items)))

(defn- indexed-candidates
  "The objects of `index` whose cells the rect `r` touches, each once."
  [index {:keys [x y width height]}]
  (distinct (for [i (range (js/Math.floor (/ x cell-size)) (inc (js/Math.floor (/ (+ x width) cell-size))))
                  j (range (js/Math.floor (/ y cell-size)) (inc (js/Math.floor (/ (+ y height) cell-size))))
                  o (get index [i j])]
              o)))

(defn- containing-parent-id
  "The topmost object around `object` that takes children and takes it,
  else its nearest group. Original: rEc."
  [items object ctx]
  (let [r (get-in object [:data :rect])
        group-id (nearest-group-id items object)
        own (:item-id object)
        candidates (for [o (if-let [index (:index ctx)] (when r (keep #(get items (:item-id %)) (indexed-candidates index r))) (vals items))
                         :let [pr (get-in o [:data :rect])]
                         :when (and (not= own (:item-id o)) (not (:deleted o))
                                    (or (auto-group? o) (occludes-auto-grouping? o)) pr r
                                    ;; Only objects it touches (the spatial index's query),
                                    ;; where they show.
                                    (overlapping? pr r)
                                    (if-let [c (object-clip-rect items o)] (overlapping? r c) true)
                                    ;; Not one of its own descendants.
                                    (not-any? #(= own (:item-id %)) (ancestors-of items o))
                                    (= group-id (nearest-group-id items o)))]
                     o)
        ;; Topmost first; what an occluding object lies over takes nothing but frames. Original: lEc.
        sorted (sort-by #(absolute-order items %) (comp - vindex/compare-keys) candidates)
        [above below] (split-with (complement occludes-auto-grouping?) sorted)
        reachable (concat above (filter frame? below))]
    (or (:item-id (some #(when (and (eligible-parent? % object ctx) (eligible-child? object %)) %) reachable))
        group-id)))

(defn- common-parent-id
  "The innermost object both `a` and `b` are, or lie, in. Original: X0d."
  [items a b]
  (let [chain #(into #{(:item-id %)} (map :item-id) (ancestors-of items %))
        common (keep items (clojure.set/intersection (chain a) (chain b)))]
    (:item-id (last (sort-by #(absolute-order items %) vindex/compare-keys common)))))

(defn- connector-parent-id
  "A connector belongs where both its ends are; one tied to a single object
  (or none, or the same at both ends) is placed like any object, or keeps
  its parent. With only one end tied (or none), the group being entered
  (`ctx`'s :active-group-id) comes first. Original: calc-parent-id :connector
  (main.js:456058) with tM."
  [items o ctx]
  (let [from (get items (get-in o [:data :from-id]))
        to (get items (get-in o [:data :to-id]))
        active (when-let [id (:active-group-id ctx)]
                 (let [g (get items id)] (when (and g (not (:deleted g))) id)))]
    (cond
      (and (nil? from) (nil? to)) (parent-id o)
      (and from (= (:item-id from) (:item-id to))) (parent-id o)
      (and from to) (or (common-parent-id items from to)
                        (containing-parent-id items (update o :data dissoc :parent-object-id) ctx))
      :else (or active (containing-parent-id items (update o :data dissoc :parent-object-id) ctx)))))

(defn calc-parent-id
  "The parent `object` belongs in among `items` (the board's objects).
  `ctx` as for eligible-parent?. Original: calc-parent-id (fHc)."
  [items object & {:as ctx}]
  (if (connector? object)
    (connector-parent-id items object ctx)
    (containing-parent-id items object ctx)))

(defn- keeps-parent?
  "Objects whose parent is part of their structure: a note keeps its own
  (the :note method of fHc), and so do a mind map node (its parent is the
  node it hangs under) and a group's member."
  [o]
  (contains? #{:mindmap :group :note} (get-in o [:data :object-type])))

(defn- dependents
  "The connectors tied to one of `ids` and not among them. Original: the dependents
  update-object (TJ) syncs the parents of after it saves an object."
  [items ids]
  (let [id-set (set ids)]
    (when (seq id-set)
      (for [o (vals items)
            :when (and (connector? o) (not (:deleted o)) (not (contains? id-set (:item-id o)))
                       (let [{:keys [from-id to-id]} (:data o)]
                         (or (contains? id-set from-id) (contains? id-set to-id))))]
        (:item-id o)))))

(defn reparented
  "The objects of `ids`, and the connectors tied to them, whose parent changes,
  with their new parents. With :adopt-only? an object only moves into a new
  parent, never out of its own (an object aligned out of its parent keeps it).
  Original: hHc (connectors last), which update-object (TJ) runs for an object and
  the connectors that depend on it."
  [items ids & {:keys [adopt-only?] :as ctx}]
  (let [args (mapcat identity (assoc (dissoc ctx :adopt-only?) :index (or (:index ctx) (candidate-index items))))
        ids (concat ids (dependents items ids))]
    (second
     (reduce (fn [[items out :as acc] id]
               (let [o (get items id)
                     p (when (and o (not (:deleted o)) (not (keeps-parent? o)))
                         (apply calc-parent-id items o args))]
                 (if (and o (not (:deleted o)) (not (keeps-parent? o))
                          (not= p (parent-id o)) (or p (not adopt-only?)))
                   (let [o (if p (assoc-in o [:data :parent-object-id] p) (update o :data dissoc :parent-object-id))]
                     [(assoc items id o) (conj out o)])
                   acc)))
             [items []]
             ;; Connectors last, once their ends have their parents.
             (sort-by #(connector? (get items %)) ids)))))

;; ---------------------------------------------------------------------------
;; Hidden children: while a group's children are shown elsewhere (a popover
;; listing them), the canvas hides them. Original: hide-children (uEc),
;; show-children (vEc), hidden-children (wEc) and hidden-object? (yEc).

(defn hide-children
  "The children of `object` are hidden on the canvas."
  [db object]
  (update-in db [::hidden-children (:parent-id object)] (fnil conj #{}) (:item-id object)))

(defn show-children
  "The children of `object` show again."
  [db object]
  (update-in db [::hidden-children (:parent-id object)] disj (:item-id object)))

(flow/reg-event ::hide-children hide-children)
(flow/reg-event ::show-children show-children)

(flow/reg-sub ::hidden-children ::hidden-children)
(flow/reg-sub ::board-hidden-children (fn [hidden board-id] (get hidden board-id)) [::hidden-children])

(flow/reg-sub ::hidden-object?
              ;; An object with no place yet, or in an object whose children are hidden.
              (fn [hidden object]
                (let [{:keys [x y]} (get-in object [:data :rect])
                      parent (get-in object [:data :parent-object-id])]
                  (boolean (or (not (and (number? x) (number? y)))
                               (and parent (contains? hidden parent))))))
              (fn [object] [::board-hidden-children (:parent-id object)]))
