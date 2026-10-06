(ns common.comment.state.read-cursor
  "Which threads of a board the user has read, kept in the board's user item
  under [:comments :read]. Original: common.comment.state.read-cursor."
  (:require [app.transit :as transit]
            [items.state.user-items :as user-items]
            [uni.flow :as flow]))

(defn set-read-cursor
  "Records that thread `root-id` of board `board-id` was read."
  [db board-id root-id]
  (if-let [item (flow/sub db ::user-items/file-user-item board-id)]
    (user-items/assoc-in-user-item-data db item [:comments :read root-id] (transit/now))
    db))

(flow/reg-event ::set-read-cursor set-read-cursor)
