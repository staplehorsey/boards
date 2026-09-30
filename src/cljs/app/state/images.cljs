(ns app.state.images
  "Image uploads in progress."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::uploads-in-progress (fn [db] (not-empty (::uploads db))))
