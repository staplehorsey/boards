(ns common.attachment.features
  "What the active workspace allows of attachments. Original:
  common.attachment.features (attachments?, max-size-mb, max-storage-mb;
  main.js:453142-453144)."
  (:require [uni.flow :as flow]
            [workspace.state.get]))

;; Whether files and videos can be uploaded: a workspace setting, on unless
;; turned off (the workspace's data [:attachments :enabled?]). Original: bOb.
(flow/reg-sub ::attachments?
              (fn [ws] (get-in ws [:data :attachments :enabled?] true))
              [:workspace.state.get/active-workspace])

;; The largest file, in MiB: the plan's :attachment-size-limit.
(flow/reg-sub ::max-size-mb
              (fn [ws] (get-in ws [:plan-features :attachment-size-limit]))
              [:workspace.state.get/active-workspace])

;; The storage the workspace may fill, in MiB: the plan's :attachment-storage-limit.
(flow/reg-sub ::max-storage-mb
              (fn [ws] (get-in ws [:plan-features :attachment-storage-limit]))
              [:workspace.state.get/active-workspace])
