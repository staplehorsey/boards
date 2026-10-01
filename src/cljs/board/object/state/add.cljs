(ns board.object.state.add
  "Adding a new object to a board. Original: board.object.state.add
  (add-object, VJ)."
  (:require [account.state.user]
            [app.transit :as transit]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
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

(defn add-object
  "Adds `object` to its board, rendered: at its :order if it has one, else on
  top. Original: VJ.
  TODO(port): adding into a parent (frames, groups) and syncing it."
  [db object]
  (let [board-id (:parent-id object)
        index (or (get-in db [:items board-id :woc :object-index]) (vindex/empty-index))
        object (-> object
                   (assoc :created (transit/now))
                   (assoc-in [:data :order] (order-key index (:item-id object) (get-in object [:data :order])))
                   (render/render-object {:theme (flow/sub db :theme.state/theme board-id)
                                          :user-id (flow/sub db :account.state.user/user-id)}))]
    (upd/update-object db object)))

(flow/reg-event ::add-object add-object)
