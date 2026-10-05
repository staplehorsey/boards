(ns items.views.cmd
  "The commands an open item adds to the command palette. Original:
  items.views.cmd (O2h, N2h; main.js:343692, 503422-503430). The commands
  register through command.registry; the menu is command.views."
  (:require [items.state :as items]
            [uni.flow :refer [<sub]]))

(defmulti commands*
  "An item's commands, by item type. Original: commands* (N2h)."
  (fn [item] (:item-type item)))

(defmethod commands* :default [_] nil)

(defn commands
  "Original: O2h."
  [item-id]
  [commands* (<sub ::items/item item-id)])
