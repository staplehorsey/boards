(ns board.object.state.add
  "Adding a new object to a board. Original: board.object.state.add
  (add-object, VJ)."
  (:require [account.state.user]
            [app.transit :as transit]
            [board.group.object.state]
            [board.group.state :as group]
            [board.viewport.state]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [geom.rect :as rect]
            [theme.state]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defn- order-key
  "The order of a new object: its own key if it has one (moved past an
  object already there, after it if its id sorts later), else the top.
  Original: uOb/vOb."
  [index id key]
  (if key
    (let [other (vindex/id-at index key)]
      (cond (or (nil? other) (= other id)) key
            (pos? (compare (str id) (str other))) (vindex/key-after-key index key)
            :else (vindex/key-before-key index key)))
    (vindex/key-at-end index)))

(defn sync-parent
  "Puts each of objects `ids` of board `board-id` in the object it lies in.
  Original: hHc (board.object.state.upd/sync-parent)."
  [db board-id ids]
  (let [vk (flow/sub db :board.viewport.state/focused-pane-viewport-key)
        active (when vk (flow/sub db :board.group.object.state/active-group-id vk))]
    (reduce upd/update-object db
            (apply group/reparented (get-in db [:items board-id :woc :items]) ids
                   (when active [:active-group-id active])))))

(defn- geom-intersects? [a b]
  (and (rect/rect? a) (rect/rect? b) (rect/intersects? a b)))

(defn sync-children
  "After adding `object` that takes children, the objects around it (at its
  level) find their parents again, so the ones inside it join it; with
  :resizing? its children too, so the ones now outside leave it.
  Original: X9e (board.object.state.upd/sync-children) with iHc."
  [db {:keys [parent-id item-id] :as object} & {:keys [resizing?]}]
  (if (and (group/auto-group? object) (not (group/auto-group-drag-only? object)))
    (let [items (get-in db [:items parent-id :woc :items])
          r (get-in object [:data :rect])
          parent (get-in object [:data :parent-object-id])
          ids (->> (vals items)
                   (filter (fn [o] (and (not= item-id (:item-id o)) (not (:deleted o))
                                        (geom-intersects? (get-in o [:data :rect]) r)
                                        (let [p (get-in o [:data :parent-object-id])]
                                          (or (nil? p) (= p parent))))))
                   (sort-by #(group/absolute-order items %) vindex/compare-keys)
                   (map :item-id))
          ids (distinct (concat ids (when resizing?
                                      (keep (fn [[id o]]
                                              (when (and (not (:deleted o)) (= item-id (get-in o [:data :parent-object-id])))
                                                id))
                                            items))))]
      (if (seq ids) (sync-parent db parent-id ids) db))
    db))

(defn add-object
  "Adds `object` to its board, rendered: at its :order if it has one, else on
  top; with :sync-parent? it then joins the object it lies in, with
  :add-children? the objects inside it join it. Original: VJ."
  [db object & {:keys [sync-parent? add-children?]}]
  (let [board-id (:parent-id object)
        index (or (get-in db [:items board-id :woc :object-index]) (vindex/empty-index))
        object (-> object
                   (assoc :created (transit/now))
                   (assoc-in [:data :order] (order-key index (:item-id object) (get-in object [:data :order])))
                   (render/render-object {:theme (flow/sub db :theme.state/theme board-id)
                                          :user-id (flow/sub db :account.state.user/user-id)}))]
    (cond-> (upd/update-object db object)
      sync-parent? (sync-parent board-id [(:item-id object)])
      add-children? (sync-children object))))

(flow/reg-event ::add-object add-object)
