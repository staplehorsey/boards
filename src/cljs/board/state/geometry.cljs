(ns board.state.geometry
  "The geometry the client computed for a board's objects, as plain data:
  each object's rect, its text rects, a connector's path and label box. For
  tests and the agent layout evaluation (window.__boards.geometry), and to
  check that a board is settled: rendering every object again against the
  board as it is changes nothing (`unsettled`)."
  (:require [board.mindmap.layout :as mindmap-layout]
            [board.object.render :as render]
            [board.placeholder.state :as placeholder]
            [geom.paper :as paper]))

(defn- r1 [n] (when (number? n) (/ (js/Math.round (* n 10)) 10)))

(defn- rect-of [r]
  (when (and (map? r) (number? (:x r)) (number? (:y r)))
    {:x (r1 (:x r)) :y (r1 (:y r)) :width (r1 (or (:width r) 0)) :height (r1 (or (:height r) 0))}))

(defn- path-points
  "The anchor points of paper path `p` (its children's, for a compound
  path): enough to tell what a connector's line runs through."
  [p]
  (when (paper/path? p)
    (let [kids (paper/children-of p)]
      (if (seq kids)
        (vec (mapcat path-points kids))
        (vec (for [seg (paper/segments-of p)
                   :let [[x y] (if (number? (first seg)) seg (first seg))]
                   :when (and (number? x) (number? y))]
               {:x (r1 x) :y (r1 y)}))))))

(defn- texts [x]
  (cond (map? x) (mapcat texts (vals x))
        (sequential? x) (mapcat #(if (string? %) [%] (texts %)) x)
        :else nil))

(defn object-geometry [{:keys [item-id data] :as o}]
  (let [t (:object-type data)]
    (cond-> {:id (str item-id)
             :type (some-> t name)
             :rect (rect-of (:rect data))
             :text (if (= :frame t) (:text data) (apply str (texts (:content data))))
             :rendered (some? (or (:gfx data) (:rgfx data)))}
      (:shape-type data) (assoc :shape (name (:shape-type data)))
      (:section data) (assoc :section true)
      (:parent-object-id data) (assoc :parent (str (:parent-object-id data)))
      (:text-rect data) (assoc :textRect (rect-of (:text-rect data)))
      (:text-content-rect data) (assoc :textContentRect (rect-of (:text-content-rect data)))
      (:container-rect data) (assoc :containerRect (rect-of (:container-rect data)))
      (:needs-relayout? data) (assoc :needsRelayout true)
      (some? (:level data)) (assoc :level (:level data))
      (= :connector t) (assoc :from (some-> (:from-id data) str) :to (some-> (:to-id data) str)
                              :path (path-points (or (:cont-path data) (:baseline-path data)))
                              :labelRect (rect-of (:text-rect data)))
      (:deleted o) (assoc :deleted true))))

(defn board-objects [db board-id]
  (filter #(and (= :object (:item-type %)) (not (:deleted %)))
          (vals (get-in db [:items board-id :woc :items]))))

(defn geometry
  "The geometry of the objects of board `board-id`."
  [db board-id]
  (mapv object-geometry (board-objects db board-id)))

(defn- close? [a b]
  (cond (and (number? a) (number? b)) (< (js/Math.abs (- a b)) 1)
        (and (map? a) (map? b)) (and (= (set (keys a)) (set (keys b))) (every? #(close? (get a %) (get b %)) (keys a)))
        (and (sequential? a) (sequential? b)) (and (= (count a) (count b)) (every? true? (map close? a b)))
        :else (= a b)))

(defn rerendered
  "The board's objects rendered again against the board as it is: what a
  touch of each would give them. The objects first, then the connectors
  (which route against the others' rects and cut around their labels)."
  [db board-id]
  (let [objects (board-objects db board-id)
        {connectors true others false} (group-by #(= :connector (get-in % [:data :object-type])) objects)
        render-all (fn [db os]
                     (let [ctx (placeholder/render-context db board-id)]
                       (reduce (fn [db o]
                                 (let [r (try (render/render-object o ctx) (catch :default _ o))]
                                   (assoc-in db [:items board-id :woc :items (:item-id o)] r)))
                               db os)))
        db (render-all db others)
        ;; The mind maps laid out again from their nodes' new sizes.
        db (reduce (fn [db o] (if (and (= :mindmap (get-in o [:data :object-type])) (get-in o [:data :is-root?]))
                                (mindmap-layout/relayout db board-id (get-in db [:items board-id :woc :items (:item-id o)]))
                                db))
                   db others)
        db (render-all db (map #(get-in db [:items board-id :woc :items (:item-id %)]) connectors))]
    ;; Twice for connectors: the second time they cut around each other's new labels.
    (render-all db (map #(get-in db [:items board-id :woc :items (:item-id %)]) connectors))))

(defn unsettled
  "The objects whose geometry rendering them again would change: [{:id
  :type :before :after}]."
  [db board-id]
  (let [again (rerendered db board-id)]
    (vec (for [o (board-objects db board-id)
               :let [a (object-geometry o)
                     b (object-geometry (get-in again [:items board-id :woc :items (:item-id o)]))
                     ks [:rect :textRect :textContentRect :path :labelRect]]
               :when (not (close? (select-keys a ks) (select-keys b ks)))]
           {:id (:id a) :type (:type a) :text (:text a)
            :before (select-keys a ks) :after (select-keys b ks)}))))
