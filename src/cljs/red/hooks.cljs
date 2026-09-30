(ns red.hooks
  "Named extension points. A module registers a db -> db function under a
  hook id; the owner of the hook threads the db through every registered
  function, in registration order:

      (add-hook :app.pane.state/did-open-item-in-pane-hook ::init-board init-board)
      (apply-hooks db :app.pane.state/did-open-item-in-pane-hook pane-id item opts)"
  (:require [uni.flow :as flow]))

(defonce ^:private hooks (atom {}))

(defn remove-hook [hook-id key]
  (swap! hooks update hook-id (fn [entries] (vec (remove #(= key (first %)) entries))))
  nil)

(defn add-hook
  "Registers `f` (fn [db & args] db) under `key`, replacing a previous `key`."
  [hook-id key f]
  (remove-hook hook-id key)
  (swap! hooks update hook-id (fnil conj []) [key f])
  [hook-id key])

(defn apply-hooks [db hook-id & args]
  (reduce (fn [db [_ f]] (apply f db args)) db (get @hooks hook-id)))

(flow/reg-event ::apply-hooks apply-hooks)
