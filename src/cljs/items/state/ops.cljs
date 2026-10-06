(ns items.state.ops
  "Item operations. Original: items.state.ops (main.js:440452)."
  (:require [account.state.user]
            [app.transit :as transit]
            [items.model.tree :as tree]
            [items.state :as items]
            [items.state.access]
            [items.state.select]
            [items.state.tree :as items.tree]
            [items.url]
            [red.hooks :as hooks]
            [red.router]
            [team.state.workspace-teams]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defn update-item
  "Replaces item `item-id` with (f item & args), saving and syncing it."
  [db item-id f & args]
  (if-let [item (flow/sub db ::items/item item-id)]
    (if-let [updated (apply f item args)]
      (-> (items/upsert-item-and-sync db updated)
          (items.tree/index-item updated)
          (hooks/apply-hooks ::did-update-item updated item))
      (do (js/console.error "Updated item is nil" (str item-id)) db))
    (do (js/console.error "Item is not found in state" (str item-id)) db)))

(flow/reg-event ::update-item update-item)

(defn upsert-item
  "Adds or replaces `item`, giving a new orderable item its place at the end
  (or start) of its siblings, keeping the parent's order index and syncing
  it. Original: wH (with v9b and the did-upsert hook fLm)."
  [db item]
  (let [parent (items/get-item db (:parent-id item))
        ;; The local host confirms new items at once, with stag 0.
        item (update item :stag #(or % 0))
        item (if (and (tree/orderable-tree-item? item) (nil? (tree/order item)) parent)
               (items.tree/with-default-order item parent db)
               item)]
    (-> (items/upsert-item-and-sync db item)
        (items.tree/index-item item parent))))

(defn with-removed
  "`item` marked as removed (in the Trash) by `user-id`, or restored.
  Original: EQa."
  [item removed? user-id]
  (if removed?
    (update item :data assoc :removed (transit/now) :removed-by user-id)
    (update item :data dissoc :removed :removed-by)))

(defn select-after-delete
  "Opens the removed item's parent. Original: F5b."
  [db item]
  (flow/dispatch-next db :red.router/go (flow/sub db :items.url/best-route (:parent-id item))))

(flow/reg-event :items.state.select/select-after-delete select-after-delete)

(defmulti did-remove-item
  "After an item is removed, by item type. By default, leaves it if it was
  open. Original: did-remove-item (hLm, wsc)."
  (fn [_db item] (:item-type item)))

(defmethod did-remove-item :default [db item]
  (if (flow/sub db :items.state.select/selected-item-id? (:item-id item))
    (select-after-delete db item)
    db))

(defn remove-item
  "Moves `item` to the Trash. Original: mY. The confirmations for team homes
  and offboarding (usc) don't apply locally."
  ([db item] (remove-item db item nil))
  ([db item _opts]
   (if (and item (flow/sub db :items.state.access/can-delete? (:item-id item)))
     (let [item (with-removed item true (flow/sub db :account.state.user/user-id))]
       (-> (upsert-item db item)
           (did-remove-item item)
           (hooks/apply-hooks ::cleanup-deleted-item-hook (:item-id item))))
     db)))

(flow/reg-event ::remove-item remove-item)

(defmulti did-restore-child-item
  "After an item is restored into `parent`, by item type. Original:
  did-restore-child-item (xsc)."
  (fn [_db _parent item] (:item-type item)))
(defmethod did-restore-child-item :default [db _ _] db)

(defn restore-item
  "Takes item `item-id` out of the Trash, and the removed folders above it.
  Original: ysc."
  [db item-id]
  (loop [db db item (items/get-item db item-id) seen #{item-id}]
    (let [parent (items/get-item db (:parent-id item))
          db (if (items/removed? item)
               (let [restored (with-removed item false nil)]
                 (did-restore-child-item (upsert-item db restored) parent restored))
               db)]
      (if (and parent (#{:folder :file} (:item-type parent)) (not (seen (:item-id parent))))
        (recur db parent (conj seen (:item-id parent)))
        db))))

(flow/reg-event ::restore-item restore-item)

(defn restore-items
  "Original: zsc."
  [db item-ids]
  (reduce restore-item db item-ids))

(flow/reg-event ::restore-items restore-items)

(defn delete-permanently
  "Deletes a removed item for good. Original: Esc."
  [db item]
  (if (and (items/removed? item) (not (items/deleted? item)))
    (let [item (assoc item :deleted true)]
      (-> (upsert-item db item)
          (hooks/apply-hooks ::cleanup-deleted-item-hook (:item-id item))))
    db))

(flow/reg-event ::delete-permanently delete-permanently)

(defn- move-user-item
  "Moves the user's data for the item to its new parent. Original: bnc."
  [db {:keys [parent-id item-id new-parent-id]}]
  (let [old (get-in db [:user-items parent-id :woc :items item-id])]
    (if old
      (-> db
          (assoc-in [:user-items new-parent-id :woc :items item-id] (assoc old :parent-id new-parent-id))
          (update-in [:user-items parent-id :woc :items] dissoc item-id))
      db)))

(defn- with-new-order
  "`item`'s order key among its new siblings: after `after-item-id`, before
  `before-item-id`, or the parent's default place. Original:
  update-item-order (L9b) :default, s9b."
  [db item parent after-item-id before-item-id]
  (let [index (flow/sub db :items.state.tree/children-index (:parent-id item))
        key-of #(vindex/key-of index %)]
    (cond
      (and after-item-id (key-of after-item-id)) (tree/with-order item (vindex/key-after-key index (key-of after-item-id)))
      (and before-item-id (key-of before-item-id)) (tree/with-order item (vindex/key-before-key index (key-of before-item-id)))
      :else (items.tree/with-default-order item parent db))))

(defn- reorder-item
  "Moves `item` among its siblings. Original: ksc."
  [db item after-item-id before-item-id]
  (let [parent (items/get-item db (:parent-id item))
        item (with-new-order db item parent after-item-id before-item-id)]
    (-> (items/upsert-item-and-sync db item)
        (items.tree/index-item item parent))))

(defn move-item
  "Moves `item` into `parent-id` (or, within its parent, next to
  :after-item-id or :before-item-id). Original: CS. The confirmation for
  moving shared items (vsc) and moves across workspaces (msc) don't apply
  locally."
  ([db item parent-id] (move-item db item parent-id nil))
  ([db item parent-id {:keys [after-item-id before-item-id skip-order? item-data-updates]}]
   (let [item (some->> (:item-id item) (items/get-item db))
         item-id (:item-id item)
         parent (items/get-item db parent-id)
         ;; The original asks whether the item is a team's home (vsc, vnc)
         ;; before moving it, which looks up its parent among the teams
         ;; and reloads them when it isn't one.
         _ (when item (flow/sub db :team.state.workspace-teams/team (:parent-id item)))]
     (cond
       (nil? item) db
       (or (not (flow/sub db :items.state.access/can-move? item-id))
           (= item-id parent-id)
           (items.tree/ancestor? db item-id parent))
       db
       (not (and parent (tree/can-parent? parent)))
       (do (js/console.warn "Invalid parent for item. Ignoring move" (str item-id) (:item-type item)) db)
       (= (:parent-id item) parent-id)
       (if (or after-item-id before-item-id) (reorder-item db item after-item-id before-item-id) db)
       :else
       (let [old-parent-id (:parent-id item)
             moved (cond-> (assoc item :parent-id parent-id)
                     item-data-updates (update :data merge item-data-updates))
             moved (if skip-order? moved (with-new-order db moved parent after-item-id before-item-id))]
         (-> db
             (update-in [:items old-parent-id :woc :items] dissoc item-id)
             (cond-> (get-in db (items.tree/index-path old-parent-id))
               (update-in (items.tree/index-path old-parent-id) vindex/dissoc-id item-id))
             (move-user-item {:parent-id old-parent-id :item-id item-id :new-parent-id parent-id})
             (items/upsert-item-and-sync moved)
             (items.tree/index-item moved parent)
             (hooks/apply-hooks ::move-item-hook {:new-parent-id parent-id :old-parent-id old-parent-id
                                                  :item-id item-id})))))))

(flow/reg-event ::move-item move-item)
