(ns file.state
  "File containers in the item store."
  (:require [file.model :as file]
            [items.state :as items]))

;; A file's working copy is replaced by its type's initial copy, if it has one
;; (a board's copy holds its object indexes; see board.object.state).
(defmethod items/init-items-parent-type :file [db item]
  (if-let [woc (file/init-file-woc item)]
    (assoc-in db [:items (:item-id item) :woc] woc)
    db))
