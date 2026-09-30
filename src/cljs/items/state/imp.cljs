(ns items.state.imp
  "Files created by importing. The original finished imports on the server;
  locally there is no import service, so the pending import marker is cleared."
  (:require [items.state :as items]
            [uni.flow :as flow]))

(defn backend-import [db item]
  (if-let [current (items/get-item db (:item-id item))]
    (items/upsert-item-and-sync db (update current :data dissoc :import-id))
    db))

(flow/reg-event ::backend-import backend-import)
