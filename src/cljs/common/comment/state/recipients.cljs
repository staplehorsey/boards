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
