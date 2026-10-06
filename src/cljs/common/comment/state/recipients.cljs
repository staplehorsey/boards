(ns common.comment.state.recipients
  "Who can be mentioned in a comment. Original: common.comment.state.recipients
  (load-attached-to-recipients, recipients-request-success/-fail). The
  recipients come from the server's members and the item's viewers, which
  the local host has none of: the request fails.
  TODO(server): the recipients request."
  (:require [uni.flow :as flow]))

(defn recipients-request-fail
  "Original: the failure of the recipients request."
  [db & _]
  (assoc-in db [::root :status] :failed))

(flow/reg-event ::recipients-request-fail recipients-request-fail)

(defn load-attached-to-recipients
  "Asks for the recipients of the thread being written. Original: Frk."
  [db & _]
  (flow/call-event db ::recipients-request-fail))

(flow/reg-event ::load-attached-to-recipients load-attached-to-recipients)

(defn load-reply-recipients
  "Asks for the recipients of the reply being written: the request fails here too."
  [db & _]
  (flow/call-event db ::recipients-request-fail))

(flow/reg-event ::load-reply-recipients load-reply-recipients)
