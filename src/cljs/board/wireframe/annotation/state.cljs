(ns board.wireframe.annotation.state
  "Placing an annotation: the press starts, the release adds it. Original:
  board.wireframe.annotation.state (add-start, add-finish)."
  (:require [board.movable.views.add :as add-views]
            [board.placeholder.state :as placeholder]
            [uni.flow :as flow]))

(defn next-number
  "The number a new numbered annotation of board `board-id` takes: one more
  than the highest there."
  [db board-id]
  (->> (vals (get-in db [:items board-id :woc :items]))
       (keep #(get-in % [:data :annotation-number]))
       (reduce max 0)
       inc))

;; The arrow's tip is where the pointer is, which the placeholder follows
;; already, so a press has nothing more to set.
(flow/reg-event ::add-start (fn [db _vk] db))

(flow/reg-event ::add-finish
                (fn [db vk]
                  (let [object (placeholder/placeholder-object db)
                        db (if (and object (get-in object [:data :annotation-number?]))
                             (placeholder/update-placeholder-object
                              db (assoc-in object [:data :annotation-number] (next-number db (:parent-id object)))
                              :visible? true)
                             db)]
                    (add-views/add-finish db vk))))
