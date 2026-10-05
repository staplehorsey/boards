(ns command.root
  "The command menu's state root. Original: :command.root/root (E8d, BV)."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::root (fn [db] (::root db)))

(defn update-root
  "Original: BV."
  [db f & args]
  (update db ::root #(apply f % args)))
