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

(defn add-object
  "Adds `object` on top of its board, rendered. Original: VJ.
  TODO(port): adding into a parent (frames, groups) and syncing it."
  [db object]
  (let [board-id (:parent-id object)
        index (get-in db [:items board-id :woc :object-index])
        object (-> object
                   (assoc :created (transit/now))
                   (assoc-in [:data :order] (vindex/key-at-end (or index (vindex/empty-index))))
                   (render/render-object {:theme (flow/sub db :theme.state/theme board-id)
                                          :user-id (flow/sub db :account.state.user/user-id)}))]
    (upd/update-object db object)))

(flow/reg-event ::add-object add-object)
