(ns common.reactions.state
  "The emoji picker's custom emojis. Original: common.reactions.state.
  The workspace has no custom emojis locally, so there is nothing to fetch.
  TODO(server): fetch the workspace's custom emojis."
  (:require [uni.flow :as flow]))

(flow/reg-event ::fetch-custom-emojis (fn [db] db))
