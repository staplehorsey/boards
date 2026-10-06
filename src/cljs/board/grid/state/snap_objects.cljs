(ns board.grid.state.snap-objects
  "Snapping objects to the grid: positions round to the nearest grid line,
  resizable sizes grow to the next one, children follow their parent.
  Original: board.grid.state.snap-objects (gHg, eHg), with the per-type
  snap? rules (qOf)."
  (:require [board.connector.model :as connector]
            [board.grid.state :as grid]
            [board.movable.views.selection :as sel]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.undo.state :as undo]
            [items.state :as items]
            [theme.state]
            [uni.flow :as flow]))

;; Whether an object snaps to the grid, given the object it lies in.
;; Original: snap? (qOf).
(defmulti snap?
  (fn [object _parent] (get-in object [:data :object-type])))
(defmethod snap? :default [_ _] true)
(defmethod snap? :mindmap [_ _] false)
(defmethod snap? :note [_ parent] (not= :stack (get-in parent [:data :object-type])))
(defmethod snap? :task [_ parent] (not= :stack (get-in parent [:data :object-type])))

(defn- round-to
  "Original: lK."
  [a g]
  (let [lo (- a (mod a g)) hi (+ lo g)]
    (if (< (- a lo) (- hi a)) lo hi)))

(defn- ceil-to
  "Original: zJc."
  [a g]
  (let [c (mod a g)] (if (pos? c) (+ (- a c) g) a)))

(defn- children [db board-id id]
  (filter #(and (= id (get-in % [:data :parent-object-id])) (not (:deleted %)))
          (vals (get-in db [:items board-id :woc :items]))))

(defn- reroute-connectors [db board-id moved-ids]
  (let [theme (flow/sub db :theme.state/theme board-id)]
    (reduce (fn [db c]
              (if (and (= :connector (get-in c [:data :object-type])) (not (:deleted c))
                       (some #(connector/attached? c %) moved-ids))
                (let [routed (connector/reroute c #(get-in db [:items board-id :woc :items %]) theme (connector/items-siblings (get-in db [:items board-id :woc :items])))]
                  (if (= routed c) db (upd/update-object db routed)))
                db))
            db (vals (get-in db [:items board-id :woc :items])))))

(defn- snap-connector
  "Snaps connector `c` (moved by `delta`): its elbow's runs, its attached
  ends within their objects (kept inside them), and its free ends.
  Original: dHg (cHg, aHg, bHg)."
  [db c g delta]
  (let [{:keys [from-id to-id from-pos to-pos connector-type]} (:data c)
        lookup #(get-in db [:items (:parent-id c) :woc :items %])
        snap #(round-to % g)
        attached (fn [c rel-k object]
                   (let [rel (get-in c [:data rel-k])
                         {:keys [x y width height] :as r} (get-in object [:data :rect])
                         abs (connector/end-pos r rel)
                         snapped (cond-> (update abs :y snap) (not (:dy rel)) (update :x snap))]
                     (if (= abs snapped)
                       c
                       (let [rx (if (zero? width) 0 (/ (- (:x snapped) x) width))
                             ry (if (zero? height) 0 (/ (- (:y snapped) y) height))
                             rx (if (= (:x snapped) (js/Math.floor (+ x (/ width 2)))) 0.5 rx)
                             ry (if (= (:y snapped) (js/Math.floor (+ y (/ height 2)))) 0.5 ry)
                             clamp #(max 0 (min 1 %))]
                         (assoc-in c [:data rel-k] (cond-> (assoc rel :rx rx :ry ry)
                                                     (:rx rel) (update :rx clamp)
                                                     (:ry rel) (update :ry clamp)))))))
        free (fn [c k pos]
               (let [p (-> pos (update :x + (:x delta)) (update :y + (:y delta)) (update :x snap) (update :y snap))]
                 (if (= p pos) c (assoc-in c [:data k] p))))
        from (some-> from-id lookup)
        to (some-> to-id lookup)
        snapped (cond-> c
                  (= :elbow connector-type)
                  (update-in [:data :edges]
                             (fn [es] (mapv (fn [e] (cond-> e
                                                      (:x e) (update :x #(snap (+ % (:x delta))))
                                                      (:y e) (update :y #(snap (+ % (:y delta))))))
                                            es)))
                  from (attached :from-rel from)
                  to (attached :to-rel to)
                  (and (nil? from-id) from-pos) (free :from-pos from-pos)
                  (and (nil? to-id) to-pos) (free :to-pos to-pos))]
    (if (= snapped c)
      db
      (upd/update-object db (connector/reroute snapped lookup (flow/sub db :theme.state/theme (:parent-id c)) (connector/items-siblings (get-in db [:items (:parent-id c) :woc :items])))))))

(defn- snap-object
  "Snaps `object` moved by `delta`, then its children. Original: eHg."
  [[db seen] object g delta]
  (let [{:keys [item-id parent-id]} object]
    ;; A stroke's rect follows its path, so setting it changes nothing in the
    ;; original either.
    (cond
      (seen item-id) [db seen]
      (= :connector (get-in object [:data :object-type]))
      [(snap-connector db (items/get-item db item-id) g delta) (conj seen item-id)]
      (= :freehand (get-in object [:data :object-type])) [db seen]
      :else
      (let [seen (conj seen item-id)
            rect (get-in object [:data :rect])
            fixed? (get-in object [:data :autosize])
            moved (-> rect (update :x + (:x delta)) (update :y + (:y delta)))
            parent (get-in db [:items parent-id :woc :items (get-in object [:data :parent-object-id])])
            snapped (if (snap? object parent)
                      (cond-> (-> moved (update :x round-to g) (update :y round-to g))
                        (and (not fixed?) (sel/resizable-width? object)) (update :width ceil-to g)
                        (and (not fixed?) (sel/resizable-height? object)) (update :height ceil-to g))
                      moved)
            db (if (= snapped rect)
                 db
                 (upd/update-object db (render/render-object (assoc-in object [:data :rect] snapped)
                                                             (placeholder/render-context db parent-id))))
            child-delta {:x (- (:x snapped) (:x rect)) :y (- (:y snapped) (:y rect))}]
        (reduce (fn [acc c] (snap-object acc c g child-delta))
                [db seen] (children db parent-id item-id))))))

(defn snap-objects-to-grid
  "Original: gHg."
  [db vk ids]
  (let [g (flow/sub db ::grid/grid-size vk)
        ;; Connectors last, after what they join. Original: G7b :connectors-last?.
        objects (sort-by #(= :connector (get-in % [:data :object-type])) (keep #(items/get-item db %) ids))
        [db seen] (reduce (fn [acc o] (snap-object acc o g {:x 0 :y 0})) [db #{}] objects)]
    (-> (reroute-connectors db (:file-id vk) seen)
        (undo/reg-checkpoint :operation :undo/snap-to-grid))))

(flow/reg-event ::snap-objects-to-grid snap-objects-to-grid)
