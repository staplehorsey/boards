(ns board.compound.selection
  "The selected part (sub-object) of a compound object, such as a sequence
  diagram's participant or event: {:sub-object-type :identifier} (events also
  :endpoint-keys), kept per compound object while it is the only thing
  selected. Original: board.compound.selection (main.js:499110-499196)."
  (:require [board.selection.state]
            [red.hooks :as hooks]
            [uni.flow :as flow]))

(flow/reg-sub ::sub-selection (fn [db] (::sub-selection db)))

(flow/reg-sub ::selected-sub-object
              (fn [selections id] (get selections id))
              [::sub-selection])

(defn selected-sub-object "The selected part of compound `id` in `db`." [db id] (get-in db [::sub-selection id]))

(defn select-sub-object [db id sub] (assoc-in db [::sub-selection id] sub))

(defn clear-selection [db id] (update db ::sub-selection dissoc id))

(flow/reg-event ::select-sub-object select-sub-object)
(flow/reg-event ::clear-selection clear-selection)

;; A compound that isn't the only thing selected has no selected part.
;; Original: board.selection.state/on-object-deselected (S_c).
(hooks/add-hook :board.selection.state/on-selection-changed-hook ::clear-sub-selection
                (fn [db _vk ids _before]
                  (let [only (when (= 1 (count ids)) (first ids))]
                    (update db ::sub-selection #(into {} (filter (fn [[id _]] (= id only))) %)))))
