(ns items.state.tree
  "Sibling order in the item tree. A parent that indexes its children keeps a
  vindex of their :order keys at [:items parent-id :woc ::index]."
  (:require [items.model.tree :as tree]
            [items.state :as items]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defn index-path [parent-id] [:items parent-id :woc ::index])

(flow/reg-sub ::children-index
              (fn [woc _] (or (::index woc) (vindex/empty-index)))
              (fn [parent-id] [:items.state/parent-woc parent-id]))

;; Children in display order: by the parent's order index when it keeps one,
;; otherwise sorted by type rules (file.model/sort-file-children).
(flow/reg-sub ::ordered-indexed-child-ids
              (fn [{:keys [index precat-ids]}]
                (let [ids (vindex/ordered-ids index)] (if (seq precat-ids) (concat precat-ids ids) ids)))
              (fn [parent-id] {:index [::children-index parent-id]}))

(defmulti sort-children
  "Order of children for parents without an order index, by parent type."
  (fn [parent _children] (:item-type parent)))
(defmethod sort-children :default [_ children] children)

(flow/reg-sub ::ordered-dynamic-child-ids
              (fn [children parent]
                (->> (vals children)
                     (filter #(and (tree/orderable-tree-item? %) (not (items/deleted? %)) (not (items/removed? %))))
                     (sort-children parent)
                     (map :item-id)))
              (fn [parent] [:items.state/parent-children (:item-id parent)]))

(flow/reg-sub ::ordered-child-ids'
              (fn [ids _] ids)
              (fn [parent]
                (if (tree/index-children? parent)
                  [::ordered-indexed-child-ids (:item-id parent)]
                  [::ordered-dynamic-child-ids parent])))

(flow/reg-sub ::ordered-child-ids (fn [ids _] ids) (fn [parent-id] [::ordered-child-ids' [:items.state/item parent-id]]))
(flow/reg-sub ::ordered-child-ids-with-limit (fn [ids _ limit] (take limit ids)) (fn [parent-id _] [::ordered-child-ids parent-id]))
(flow/reg-sub ::child-ids-count (fn [ids _] (count ids)) (fn [parent-id] [::ordered-child-ids parent-id]))

(defn with-default-order
  "Gives `item` an order key at the end of its siblings (or the start, for
  parents that add children on top)."
  [item parent db]
  (let [index (flow/sub db ::children-index (:parent-id item))]
    (tree/with-order item (if (tree/add-child-by-default-on-top? parent)
                            (vindex/key-at-start index)
                            (vindex/key-at-end index)))))

(defn index-item
  "Updates the parent's order index for `item` (added, moved or removed)."
  ([db item] (index-item db item (items/get-item db (:parent-id item))))
  ([db item parent]
   (if (and (tree/index-children? parent)
            (or (tree/orderable-tree-item? item) (tree/moved? item)))
     (let [path (index-path (:parent-id item))
           id (:item-id item)]
       (cond
         (or (items/deleted? item) (items/removed? item)) (update-in db path vindex/dissoc-id id)
         (tree/moved? item) (update-in db path vindex/dissoc-id (get-in item [:data :item-id]))
         (nil? (tree/order item)) (update-in db path vindex/assoc-id id nil)
         ;; A key another sibling holds (both made at once): just after or before it
         ;; (the original's uOb with u9b/Nsc), saved and marked to be written back.
         :else (let [index (or (get-in db path) (vindex/empty-index))
                     k (vindex/free-key index id (tree/order item))
                     db (assoc-in db path (vindex/assoc-id index id k))]
                 (if (= k (tree/order item))
                   db
                   (-> db
                       (items/upsert-item (tree/with-order (or (items/get-item db id) item) k))
                       (update :sync/write-back (fnil conj #{}) id))))))
     db)))

(defn item-hierarchy
  "`item-id`'s item followed by its ancestors, nearest first. (A workspace is
  its own parent, which ends the walk.)"
  [db item-id]
  (loop [id item-id seen #{} out []]
    (let [item (items/get-item db id)]
      (if (or (nil? item) (contains? seen id))
        out
        (recur (:parent-id item) (conj seen id) (conj out item))))))

(flow/reg-sub ::item-head-hierarchy
              ;; The heads of an item and its ancestors, nearest first. Original: N9b.
              (fn [heads head]
                (loop [head head seen #{(:item-id head)} out []]
                  (if (nil? head)
                    out
                    (let [out (conj out head)
                          parent-id (:parent-id head)]
                      (if (and parent-id (not (contains? seen parent-id)))
                        (recur (get heads parent-id) (conj seen parent-id) out)
                        out)))))
              [:items.state/item-heads])

(flow/reg-sub ::item-hierarchy'
              ;; The items of those heads. Original: O9b.
              (fn [items _heads] (vec (take-while some? items)))
              (fn [heads] (mapv (fn [{:keys [parent-id item-id]}] [:items.state/item parent-id item-id]) heads)))

;; Built from the heads, so it updates only when the item or an ancestor
;; changes (the same items as `item-hierarchy`). Original: P9b.
(flow/reg-sub ::item-hierarchy
              (fn [items _item-id] items)
              (fn [item-id] [::item-hierarchy' [::item-head-hierarchy [:items.state/item-head item-id]]]))

(defn ancestor?
  "Whether `ancestor-id` is `item`'s parent or above it. Original:
  :items.state.tree/is-ancestor? (R9b)."
  [db ancestor-id item]
  (or (= (:parent-id item) ancestor-id)
      (boolean (some #(= ancestor-id (:item-id %)) (item-hierarchy db (:parent-id item))))))

(flow/reg-sub ::is-ancestor? ancestor?)
