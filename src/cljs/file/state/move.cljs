(ns file.state.move
  "Moving files chosen in a folder page. Original: file.state.move (Rxi, Sxi;
  main.js:359019-359040, 511575)."
  (:require [folder.multiselect.state :as multiselect]
            [items.state :as items]
            [items.state.ops :as ops]
            [uni.flow :as flow]))

(defn move-files
  "Moves `item-ids` into `parent-id`. Original: Rxi. (Moving into another
  workspace, which the original also handles here, doesn't apply locally.)"
  [db item-ids _workspace parent-id]
  (reduce (fn [db item-id]
            (if (not= item-id parent-id)
              (ops/move-item db (items/get-item db item-id) parent-id)
              db))
          db item-ids))

(flow/reg-event ::move-files move-files)

(defn move-multiselected-files
  "Original: Sxi."
  [db workspace parent-id pane-id]
  (if-let [ids (not-empty (flow/sub db ::multiselect/selected-item-ids pane-id))]
    (-> (move-files db ids workspace parent-id)
        (multiselect/clear-selection pane-id))
    db))

(flow/reg-event ::move-multiselected-files move-multiselected-files)
