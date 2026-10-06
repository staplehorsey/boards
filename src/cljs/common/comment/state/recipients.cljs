(ns common.comment.state.recipients
  "Who a comment tells and who it can mention. Original:
  common.comment.state.recipients (load-attached-to-recipients,
  recipients-request-success/-fail, comment-recipients).
  The recipients come from our server (`items.comments.recipients`): the
  workspace's members and teams (who can be mentioned), the people a new
  comment on the item notifies (the thread's participants and a task's
  followers), and the thread's participants. The request is made when a
  comment is started and again, at most every 5 seconds, as it is written.
  Without a server (the local app) there is no one to tell, and the
  request fails as it does in the original offline."
  (:require [account.state.user]
            [app.api :as api]
            [uni.flow :as flow]))

(def ^:private refetch-ms "Original: ZRh asks again after 5 seconds." 5000)

(flow/reg-sub ::root ::root)

(defn recipients-of
  "The recipients (the server's answer) of item `item-id`, or nil."
  [root item-id]
  (get-in root [item-id :recipients]))

(flow/reg-sub ::recipients (fn [root item-id] (recipients-of root item-id)) [::root])

(defn should-fetch?
  "Whether the recipients of an item are asked for: not while a request is
  out, and not again within 5 seconds of the last answer. Original: ZRh."
  [{:keys [requesting? requested-at]} now]
  (cond requesting? false
        requested-at (< refetch-ms (- now requested-at))
        :else true))

(defn recipients-request-success
  "Original: XRh (recipients-request-success)."
  [db item-id body]
  (assoc-in db [::root item-id] {:recipients body :requested-at (js/Date.now) :requesting? false}))

(flow/reg-event ::recipients-request-success recipients-request-success)

(defn recipients-request-fail
  "Original: YRh (recipients-request-fail): the item has no recipients."
  [db item-id & _]
  (update db ::root dissoc item-id))

(flow/reg-event ::recipients-request-fail recipients-request-fail)

(defn- request-for
  "Asks the server for the recipients of `item-id`. Original: $Rh."
  [db item-id]
  (if (and item-id (api/server-mode?) (should-fetch? (get-in db [::root item-id]) (js/Date.now)))
    (do (-> (api/call! "items.comments.recipients" {:item-id item-id})
            (.then #(flow/dispatch ::recipients-request-success item-id %))
            (.catch (fn [_] (flow/dispatch ::recipients-request-fail item-id))))
        (assoc-in db [::root item-id :requesting?] true))
    db))

(defn load-attached-to-recipients
  "Asks for the recipients of the thread being written, on item `item-id` (its
  thread, else its object; see board.comment.state/open-item-id). Original: Frk."
  [db item-id & _]
  (request-for db item-id))

(flow/reg-event ::load-attached-to-recipients load-attached-to-recipients)

(defn load-reply-recipients
  "Asks for the recipients of the reply being written. Original: ssl."
  [db item-id & _]
  (request-for db item-id))

(flow/reg-event ::load-reply-recipients load-reply-recipients)

(defn notified
  "The ids of the people a comment tells, from the recipients (the server's
  answer), besides the user and the people the comment mentions."
  [recipients user-id mentioned-ids]
  (->> (concat (:notified-ids recipients) mentioned-ids)
       (remove #(= % user-id))
       distinct
       vec))

(defn names
  "The names of `ids` among the recipients' members."
  [recipients ids]
  (let [by-id (into {} (map (juxt :user-id :name)) (:members recipients))]
    (keep by-id ids)))

(defn notified-text
  "What the composer says of who is told: \"No one\", their names (when `n`
  of them are known and up to three) or a count, then \"will be notified\".
  Original: XSh."
  [names n]
  (str (cond (zero? n) "No one"
             (and (<= n 3) (= n (count names)))
             (case n
               1 (first names)
               2 (str (first names) " and " (second names))
               (str (first names) ", " (second names) " and " (nth names 2)))
             :else (str n (if (= 1 n) " person" " people")))
       " will be notified"))
