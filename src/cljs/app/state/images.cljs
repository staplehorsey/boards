(ns app.state.images
  "Image and file uploads in progress, by attachment id (see
  common.attachment.state). Original: app.state.images."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::uploads-in-progress (fn [db] (not-empty (::uploads db))))
