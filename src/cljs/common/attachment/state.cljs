(ns common.attachment.state
  "Uploads of attachments in progress: attachment id -> the fraction stored,
  which app.state.images/uploads-in-progress (checked before an export) reads.
  Original: common.attachment.state (upload-attachment, notify-progress;
  main.js:225583 and its siblings)."
  (:require [app.state.images :as images]
            [uni.flow :as flow]))

(defn upload-attachment
  "An upload of attachment `attachment-id` begins."
  [db attachment-id]
  (assoc-in db [::images/uploads attachment-id] 0))

(defn notify-progress
  "`fraction` of attachment `attachment-id` is stored."
  [db attachment-id fraction]
  (cond-> db (contains? (::images/uploads db) attachment-id) (assoc-in [::images/uploads attachment-id] fraction)))

(defn finish-upload
  "The upload is over, one way or the other."
  [db attachment-id]
  (let [db (update db ::images/uploads dissoc attachment-id)]
    (cond-> db (empty? (::images/uploads db)) (dissoc ::images/uploads))))

(flow/reg-event ::upload-attachment upload-attachment)
(flow/reg-event ::notify-progress notify-progress)
(flow/reg-event ::finish-upload finish-upload)
