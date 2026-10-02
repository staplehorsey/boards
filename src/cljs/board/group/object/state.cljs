(ns board.group.object.state
  "The entered (active) group of a viewport: clicks select inside it.
  Original: board.group.object.state (mVc, tM; main.js:213154-213159)."
  (:require [board.viewport-data.state :as data]
            [uni.flow :as flow]))

(flow/reg-sub ::active-group-id
              (fn [d _] (::active-group-id d))
              (fn [vk] [:board.viewport-data.state/viewport-data vk]))

(defn active-group-id [db vk] (flow/sub db ::active-group-id vk))

(defn set-active-group-id
  "Original: mVc."
  [db vk id]
  (data/update-viewport db vk assoc ::active-group-id id))

(flow/reg-event ::set-active-group-id set-active-group-id)

(defn group-ids
  "The groups `object` is in, nearest first. Original: object-group-ids (cEc)."
  [items object]
  (->> (iterate #(get items (get-in % [:data :parent-object-id])) object)
       rest
       (take-while some?)
       (filter #(= :group (get-in % [:data :object-type])))
       (map :item-id)))
