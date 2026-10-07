(ns board.clipboard.apps.connector
  "The connectors the converters of other apps' clipboards (Lucidchart, Figma) make: one between two ends
  (the place on the board and the object it is on, if any), straight or elbowed, through the points of a
  curve. They are routed as they are pasted (board.clipboard.state)."
  (:require [board.clipboard.apps.build :as build]
            [board.connector.state.add :as connector-add]))

(defn make
  "A connector of `type` (:straight or :elbow) from end `from` to end `to` ({:pos :object} of the object
  an end is on, if any), through `points`, in a rect that holds them all. Original: tSf (Lucid), FEf
  (FigJam)."
  [db vk {:keys [type from to points]}]
  (let [c (connector-add/preview db vk {:id (random-uuid)
                                        :connector-type type
                                        :from (connector-add/end (:pos from) (:object from))
                                        :to (connector-add/end (:pos to) (:object to))})]
    (cond-> (-> c
                (update :data dissoc :text-anchor)
                (assoc-in [:data :rect] (build/points-rect (concat [(:pos from) (:pos to)] points))))
      (seq points) (assoc-in [:data :points] (vec points)))))
