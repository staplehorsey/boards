(ns board.text.state
  "Text size of objects. Original: board.object.model's text size
  multimethods (mxb, WI, r_, nxb) and :board.text.state/change-text-size."
  (:require [board.object.state.upd :as upd]
            [board.undo.state :as undo]
            [uni.flow :as flow]))

(defn- object-type [o] (get-in o [:data :object-type]))

(defmulti supported-text-sizes
  "Font sizes offered for an object, smallest first. Original: mxb."
  object-type)

(defmethod supported-text-sizes :default [_] [:xs :s :m :l0 :l1 :l2])
(defmethod supported-text-sizes :text [_] [:xs :s :m :l0 :l1 :l2 :l3 :l4 :l5 :l6 :l7 :l8])

(defn font-size
  "Original: WI (default kxb)."
  [o]
  (get-in o [:data :style :font-size] :m))

(defmulti set-font-size
  "Original: r_ (default lxb)."
  (fn [o _] (object-type o)))

(defmethod set-font-size :default [o size] (assoc-in o [:data :style :font-size] size))

(defmethod set-font-size :simple-note [o size]
  (update-in o [:data :style] assoc :font-size size :autosize-text? false))

(defn next-text-size
  "The size one step down (`smaller?`) or up from `current`, clamped.
  Original: nxb."
  [o smaller? current]
  (let [sizes (cond-> (supported-text-sizes o) smaller? reverse)]
    (or (second (drop-while #(not= % current) sizes)) (last sizes))))

(defn change-text-size
  "One size step for each of `ids`. Original: RJg."
  [db ids smaller?]
  (-> (reduce (fn [db id]
                (upd/update-object-f db id (fn [o] (set-font-size o (next-text-size o smaller? (font-size o))))))
              db ids)
      (undo/reg-checkpoint :operation :undo/set-font-size)))

(flow/reg-event ::change-text-size change-text-size)
