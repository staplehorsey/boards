(ns board.grid.state.snap-objects
  "Snapping objects to the grid: positions round to the nearest grid line,
  resizable sizes grow to the next one, children follow their parent.
  Original: board.grid.state.snap-objects (gHg, eHg).
  TODO(port): connectors' free ends and anchors (dHg), and the per-type
  snap? rules (qOf: notes in task lists, mind maps, tasks in stacks)."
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
                (let [routed (connector/reroute c #(get-in db [:items board-id :woc :items %]) theme)]
                  (if (= routed c) db (upd/update-object db routed)))
                db))
            db (vals (get-in db [:items board-id :woc :items])))))

(defn- snap-object
  "Snaps `object` moved by `delta`, then its children. Original: eHg."
  [[db seen] object g delta]
  (let [{:keys [item-id parent-id]} object]
    ;; A stroke's rect follows its path, so setting it changes nothing in the
    ;; original either.
    (if (or (seen item-id) (#{:connector :freehand} (get-in object [:data :object-type])))
      [db seen]
      (let [seen (conj seen item-id)
            rect (get-in object [:data :rect])
            fixed? (get-in object [:data :autosize])
            moved (-> rect (update :x + (:x delta)) (update :y + (:y delta)))
            snapped (cond-> (-> moved (update :x round-to g) (update :y round-to g))
                      (and (not fixed?) (sel/resizable-width? object)) (update :width ceil-to g)
                      (and (not fixed?) (sel/resizable-height? object)) (update :height ceil-to g))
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
        objects (keep #(items/get-item db %) ids)
        [db seen] (reduce (fn [acc o] (snap-object acc o g {:x 0 :y 0})) [db #{}] objects)]
    (-> (reroute-connectors db (:file-id vk) seen)
        (undo/reg-checkpoint :operation :undo/snap-to-grid))))

(flow/reg-event ::snap-objects-to-grid snap-objects-to-grid)
