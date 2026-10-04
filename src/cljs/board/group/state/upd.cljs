(ns board.group.state.upd
  "Grouping and ungrouping the selection. A group is an object of type
  :group whose children name it as their :parent-object-id; its rect follows
  its children. Original: board.group.state.upd (iEf, jEf, cEf;
  main.js:276525-276620, 476221-476232).
  TODO(port): grouping inside an active group, groups left with fewer than two
  children ungrouping themselves (eEf, dEf), and the can-group? and lock
  rules per type."
  (:require [board.object.state.del :as del]
            [board.object.state.upd :as upd]
            [board.selection.state :as selection]
            [board.undo.state :as undo]
            [geom.rect :as rect]
            [red.hooks :as hooks]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defn- objects [db board-id] (get-in db [:items board-id :woc :items]))
(defn- index [db board-id] (or (get-in db [:items board-id :woc :object-index]) (vindex/empty-index)))
(defn- parent-object-id [o] (get-in o [:data :parent-object-id]))
(defn- group? [o] (= :group (get-in o [:data :object-type])))

(defn- absolute-order
  "An object's order within the whole board: its ancestors' orders first.
  Original: I7b."
  [items o]
  (loop [o o key (get-in o [:data :order])]
    (if-let [p (get items (parent-object-id o))]
      (recur p (into (conj (vec (get-in p [:data :order])) -2147483648) key))
      key)))

(defn children
  "The live children of object `id`, topmost first."
  [db board-id id]
  (let [items (objects db board-id)]
    (->> (vals items)
         (filter #(and (= id (parent-object-id %)) (not (:deleted %))))
         (sort-by #(get-in % [:data :order]) (comp - vindex/compare-keys)))))

(defn groupable-selected-objects
  "The selected objects, topmost first, when there are at least two.
  Original: ZDf (L7b sorts them by their order in the board)."
  [db vk]
  (let [items (objects db (:file-id vk))
        selected (flow/sub db ::selection/selected-objects vk)]
    (when (<= 2 (count selected))
      (sort-by #(absolute-order items %) (comp - vindex/compare-keys) selected))))

(flow/reg-sub ::groupable-selected-objects (fn [db vk] (groupable-selected-objects db vk)))

(flow/reg-sub ::can-group-selected?
              ;; Original: $Df.
              (fn [objects _] (boolean (seq objects)))
              (fn [vk] [::groupable-selected-objects vk]))

(flow/reg-sub ::group-selected?
              ;; Original: kEf.
              (fn [objects _] (boolean (some group? objects)))
              (fn [vk] [:board.selection.state/selected-objects vk]))

(def ^:dynamic ^:private *syncing* false)

(defn- sync-group-rect
  "Fits group `id`'s rect around its children (a group without children keeps
  its rect)."
  [db board-id id]
  (let [g (get (objects db board-id) id)
        r (rect/bounding-rect (map #(get-in % [:data :rect]) (children db board-id id)))]
    (if (and g (group? g) (not (:deleted g)) r (not= r (get-in g [:data :rect])))
      (binding [*syncing* true] (upd/update-object db (assoc-in g [:data :rect] r)))
      db)))

;; A child changing (its rect, or leaving or joining a group) re-fits the
;; groups it was and is in. Original: the group's sync-parent.
(hooks/add-hook :board.object.state.upd/did-modify-object-hook ::sync-groups
                (fn [db object before]
                  (if *syncing*
                    db
                    (let [board-id (:parent-id object)
                          ids (distinct (keep parent-object-id [object before]))]
                      (reduce #(sync-group-rect %1 board-id %2) db ids)))))

(defn group-selected-objects
  "Groups the selected objects: the group goes just above the topmost, its
  children just above it in turn. Original: iEf."
  [db vk]
  (if-let [os (seq (groupable-selected-objects db vk))]
    (let [board-id (:file-id vk)
          parent (parent-object-id (first os))
          k (vindex/key-after-key (index db board-id) (get-in (first os) [:data :order]))
          group {:item-id (random-uuid) :parent-id board-id :item-type :object
                 :data (cond-> {:object-type :group :order k :v 91
                                :rect (rect/bounding-rect (map #(get-in % [:data :rect]) os))}
                         parent (assoc :parent-object-id parent))}
          ;; (Added as is: a group has no creation time or gfx.)
          db (upd/update-object db group)
          db (reduce (fn [db o]
                       (let [o (get (objects db board-id) (:item-id o))]
                         (upd/update-object db (-> o
                                                   (assoc-in [:data :parent-object-id] (:item-id group))
                                                   (assoc-in [:data :order] (vindex/key-after-key (index db board-id) k))))))
                     db os)]
      (-> db
          (undo/reg-checkpoint :operation :undo/group)
          (selection/select-object vk (get (objects db board-id) (:item-id group)))))
    db))

(flow/reg-event ::group-selected-objects group-selected-objects)

(defn ungroup-groups
  "Releases the children of `group-ids` to the groups' parents, deletes the
  groups and selects the children. Original: cEf."
  [db vk group-ids]
  (let [board-id (:file-id vk)
        selected-before (selection/selected-object-ids db vk)
        released (for [id group-ids
                       :let [g (get (objects db board-id) id)]
                       c (children db board-id id)]
                   (if-let [p (parent-object-id g)]
                     (assoc-in c [:data :parent-object-id] p)
                     (update c :data dissoc :parent-object-id)))
        db (reduce upd/update-object db released)
        db (del/delete-objects db (map #(get (objects db board-id) %) group-ids))]
    (-> (selection/set-selected-object-ids db vk (map :item-id released))
        (undo/reg-checkpoint :selected-object-ids selected-before :operation :undo/ungroup))))

(flow/reg-event ::ungroup-groups ungroup-groups)

(defn ungroup-selected-objects
  "Ungroups the selected groups. Original: jEf.
  TODO(port): ungrouping the active group when nothing selected is a group,
  and keeping the other selected objects selected."
  [db vk]
  (let [groups (filter group? (flow/sub db ::selection/selected-objects vk))]
    (if (seq groups) (ungroup-groups db vk (map :item-id groups)) db)))

(flow/reg-event ::ungroup-selected-objects ungroup-selected-objects)
