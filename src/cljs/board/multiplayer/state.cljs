(ns board.multiplayer.state
  "Showing other people's cursors. Original: board.multiplayer.state
  (hide-multiplayer-setting DWc, set-hide-multiplayer FWc).
  TODO(port): the cursors themselves and the rest of multiplayer presence."
  (:require [account.state.user :as user]
            [uni.flow :as flow]))

(flow/reg-sub ::hide-multiplayer-setting
              (fn [hide? & _] (boolean hide?))
              (fn [& _] [::user/user-data [:settings :hide-multiplayer?]]))

(defn set-hide-multiplayer [db hide?]
  (user/update-user-data db [:settings :hide-multiplayer?] hide?))

(flow/reg-event ::set-hide-multiplayer set-hide-multiplayer)
