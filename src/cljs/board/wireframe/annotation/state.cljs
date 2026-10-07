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

;; A shim that changes nothing, kept so the press dispatches the original's
;; event. The original's add-start puts the placeholder's arrow-position at the
;; press and marks the movable tool state :w-annotation-adding, which makes the
;; pointer's moves drag the arrow; here the placeholder follows the pointer
;; already (decor/layout derives the arrow from the box) and a placement press
;; is tracked by movable.views.add, so a press has nothing more to set.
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
