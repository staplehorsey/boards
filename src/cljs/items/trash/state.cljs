(ns items.trash.state
  (:require [items.model.tree :as tree]
            [items.state :as items]
            [items.state.tree]
            [uni.flow :as flow]
            [workspace.state.get]))

(flow/reg-sub ::trash-id :trash-id [:workspace.state.get/active-workspace])

(defn- with-pinned-items
  "`trash` listing `item-ids`, the last first. Original: HOb."
  [trash item-ids]
  (assoc-in trash [:data :pinned-items]
            (into {} (map-indexed (fn [i id] [id {:order [(- (count item-ids) i)]}])) item-ids)))

;; The original reads the Trash's list from the server. As the local host
;; adapter does (src/bridge.js over xgc), it lists the removed items that
;; take part in the tree.
(flow/reg-sub ::trash
              ;; Read from the item store's own subscriptions, not the whole db: worked out
              ;; again when items change, not after every change of the db (a pointer move).
              (fn [{:keys [roots heads trash-id]}]
                (let [db {:items roots :item-ids heads}]
                  (when-let [trash (items/get-item db trash-id)]
                    (with-pinned-items trash
                      (->> (items/all-items db)
                           ;; (The cheap tests first: a board's objects are most of the items.)
                           (filter #(and (items/removed? %) (not (items/deleted? %)) (tree/orderable-tree-item? %)))
                           (map :item-id))))))
              (fn [] {:roots [:items.state/parent-roots] :heads [:items.state/item-heads] :trash-id [::trash-id]}))

(flow/reg-sub ::item-or-parent-removed?
              (fn [db item-id]
                ;; Original: uG with Agc over the item and its ancestors: a
                ;; removed folder or file.
                (boolean (some #(and (#{:folder :multipage :file} (:item-type %)) (items/removed? %))
                               (items.state.tree/item-hierarchy db item-id)))))

(defn pinned-item-ids
  "The listed ids, in order. Original: GOb."
  [trash]
  (map key (sort-by (comp :order val) (get-in trash [:data :pinned-items]))))

(flow/reg-sub ::item-or-parent-deleted?
              (fn [db item-id]
                ;; Original: Cgc, over the item's ancestors.
                ;; (A deleted task is not in the trash: its page stays, with a banner.)
                (boolean (some #(and (:deleted %) (not= :task (:item-type %))) (items.state.tree/item-hierarchy db item-id)))))
