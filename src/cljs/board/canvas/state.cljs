(ns board.canvas.state
  "Where the last press on an object happened, so its release can tell a
  click from a drag. Original: board.canvas.state (main.js:205484-205507)."
  (:require [account.state.user :as user]
            [board.viewport-data.state :as data]
            [uni.flow :as flow]))

(defn save-mouse-down-context
  "`context` is {:item-id :pos}. Original: XMf."
  [db context]
  (assoc db ::mouse-down-context context))

(flow/reg-event ::save-mouse-down-context save-mouse-down-context)
(flow/reg-sub ::mouse-down-context ::mouse-down-context)

(defn save-mouse-enter-context
  "Original: $Mf."
  [db vk context]
  (data/update-viewport db vk assoc ::mouse-enter-context context))

(flow/reg-event ::save-mouse-enter-context save-mouse-enter-context)
(flow/reg-sub ::mouse-enter-context (fn [d _] (::mouse-enter-context d)) (fn [vk] [:board.viewport-data.state/viewport-data vk]))

;; Original: bNf, dNf (the user's :show-canvas-stats setting).
(flow/reg-sub ::show-stats? (fn [v & _] v) (fn [& _] [::user/user-data [:settings :show-canvas-stats]]))
(flow/reg-event ::set-show-stats
                (fn [db show?] (user/update-user-data db [:settings :show-canvas-stats] show?)))
