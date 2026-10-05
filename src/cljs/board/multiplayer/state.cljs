(ns board.multiplayer.state
  "Showing other people's cursors. Original: board.multiplayer.state
  (hide-multiplayer-setting DWc, set-hide-multiplayer FWc, the presence
  root VWc and its file-users/file-user-ids/file-user-pos subs).

  With a server, presence (each other connection's pointer and selection on
  a board) arrives through items.realtime.state and is kept here by board
  then connection."
  (:require [account.state.user :as user]
            [uni.flow :as flow]))

(flow/reg-sub ::hide-multiplayer-setting
              (fn [hide? & _] (boolean hide?))
              (fn [& _] [::user/user-data [:settings :hide-multiplayer?]]))

(defn set-hide-multiplayer [db hide?]
  (user/update-user-data db [:settings :hide-multiplayer?] hide?))

(flow/reg-event ::set-hide-multiplayer set-hide-multiplayer)

;; ---------------------------------------------------------------------------
;; Presence

(def ^:private user-colors
  "Original: $W.Yhc, picked by the user id's first byte modulo 9 (Zhc)."
  {0 "oklch(63% 0.177546 16)" 7 "oklch(58% 0.078269 20)" 1 "oklch(63% 0.232857 322)"
   4 "oklch(61% 0.199751 280)" 6 "oklch(59% 0.043006 81)" 3 "oklch(71% 0.149045 53)"
   2 "oklch(70% 0.1129 184)" 5 "oklch(65% 0.136676 249)" 8 "oklch(52% 0.092082 184)"})

(defn user-color
  "A user's color. Original: Zhc."
  [user-id]
  (let [n (some-> user-id str (subs 0 2) (js/parseInt 16))]
    (or (when (and n (not (js/isNaN n))) (get user-colors (mod n 9)))
        "oklch(85% 0.019119 248)")))

(defn- without-connection [boards connection]
  (into {} (keep (fn [[board users]]
                   (let [users (dissoc users connection)] (when (seq users) [board users]))))
        boards))

(defn set-presence
  "Connection `connection` of `user-id` is on `board-id` (and no other
  board), with its pointer position (board coordinates, or nil when off the
  canvas), selected object ids and display name."
  [db board-id connection user-id {:keys [pos selection name]}]
  (-> db
      (update ::mp without-connection connection)
      (assoc-in [::mp board-id connection]
                {:user-id user-id :name name :color (user-color user-id)
                 :pos (when (and (number? (:x pos)) (number? (:y pos))) {:x (:x pos) :y (:y pos)})
                 :selection (set selection)})))

(defn remove-connection [db connection] (update db ::mp without-connection connection))

(defn clear-presence [db] (dissoc db ::mp))

(flow/reg-event ::set-presence set-presence)
(flow/reg-event ::remove-connection remove-connection)
(flow/reg-event ::clear-presence clear-presence)

(flow/reg-sub ::root ::mp)
(flow/reg-sub ::file-users (fn [root file-id] (get root file-id)) [::root])
(flow/reg-sub ::file-user-ids (fn [users _] (keys users)) (fn [file-id] [::file-users file-id]))
(flow/reg-sub ::file-user (fn [users _ connection] (get users connection)) (fn [file-id _] [::file-users file-id]))
(flow/reg-sub ::file-user-pos (fn [user _ _] (:pos user)) (fn [file-id connection] [::file-user file-id connection]))
