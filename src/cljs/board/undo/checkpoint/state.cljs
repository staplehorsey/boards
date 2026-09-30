(ns board.undo.checkpoint.state
  "Undo checkpoints of the selected file, kept in its woc under :checkpoints
  and :redo-checkpoints. Original: XVc, $Vc, aWc (main.js:210463-210510)."
  (:require [items.state.select :as select]
            [uni.flow :as flow]))

(defn- checkpoints-path [db redo?]
  [:items (select/item-id db) :woc (if redo? :redo-checkpoints :checkpoints)])

(flow/reg-sub ::checkpoints (fn [db redo?] (get-in db (checkpoints-path db redo?))))
(flow/reg-sub ::undoable-changes? (fn [checkpoints] (some? (peek checkpoints))) [::checkpoints false])
(flow/reg-sub ::redoable-changes? (fn [checkpoints] (some? (peek checkpoints))) [::checkpoints true])
