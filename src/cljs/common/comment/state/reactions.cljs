(ns common.comment.state.reactions
  "Emoji reactions on comments: {:reacted-at {emoji time} :user-reactions
  {user-id #{emoji}}} in a comment's data. Original:
  common.comment.state.reactions."
  (:require [account.state.user]
            [app.transit :as transit]
            [items.state :as items]
            [uni.flow :as flow]))

(defn reactions
  "[[emoji count mine?] ...] of comment `c`, the first reacted first."
  [c user-id]
  (let [{:keys [reacted-at user-reactions]} (get-in c [:data :reactions])]
    (->> (sort-by (fn [[_ t]] (str t)) reacted-at)
         (keep (fn [[emoji _]]
                 (let [users (filter #(contains? (set (val %)) emoji) user-reactions)]
                   (when (seq users)
                     [emoji (count users) (boolean (some #(= user-id (key %)) users))])))))))

(defn- set-reaction
  "Adds (or takes back) the user's reaction `emoji` on a comment."
  [db comment-id emoji add?]
  (let [user-id (flow/sub db :account.state.user/user-id)]
    (if-let [c (items/get-item db comment-id)]
      (let [mine (set (get-in c [:data :reactions :user-reactions user-id]))
            mine (if add? (conj mine emoji) (disj mine emoji))
            c (if (seq mine)
                (assoc-in c [:data :reactions :user-reactions user-id] mine)
                (update-in c [:data :reactions :user-reactions] dissoc user-id))
            any? (some #(contains? (set (val %)) emoji) (get-in c [:data :reactions :user-reactions]))
            c (cond
                add? (update-in c [:data :reactions :reacted-at] #(if (contains? % emoji) % (assoc % emoji (transit/now))))
                (not any?) (update-in c [:data :reactions :reacted-at] dissoc emoji)
                :else c)]
        (items/upsert-item-and-sync db c))
      db)))

(flow/reg-event ::add-reaction (fn [db comment-id emoji] (set-reaction db comment-id emoji true)))
(flow/reg-event ::remove-reaction (fn [db comment-id emoji] (set-reaction db comment-id emoji false)))
