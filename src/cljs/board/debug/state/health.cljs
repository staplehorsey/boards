(ns board.debug.state.health
  "The health check of a board's objects, shown in the debug sidebar's Objects tab while nothing is
  selected: the objects that name a parent that is not there (they are not drawn, yet a
  drag-selection finds them), and the objects whose parents lead round in a cycle (they are not
  drawn and can hang the app).
  Original: board.debug.views.sidebar.health (orphaned-children-ids uDl, Zrh; children-cycles vJk,
  $rh; main.js:326152-326190, 496774)."
  (:require [items.state]
            [uni.flow :as flow]))

(defn- live-objects [items]
  (filter #(and (= :object (:item-type %)) (not (:deleted %))) (vals items)))

(defn- parent-of [items id]
  (get-in items [id :data :parent-object-id]))

(defn orphaned-children-ids
  "The ids of the objects with a :parent-object-id whose object is missing or deleted. Original: Zrh."
  [items]
  (vec (for [o (live-objects items)
             :let [p (get-in o [:data :parent-object-id])]
             :when (and p (let [parent (get items p)] (or (nil? parent) (:deleted parent))))]
         (:item-id o))))

(defn children-cycles
  "The cycles of parents, each a set of ids: the objects whose chain of parents comes back to them.
  Original: $rh."
  [items]
  (vec (distinct
        (for [id (keys items)
              :let [cycle (loop [d [] c id seen #{}]
                            (cond (and (seq d) (= c (first d))) (set d)
                                  (contains? seen c) nil
                                  :else (when-let [p (parent-of items c)]
                                          (recur (conj d c) p (conj seen c)))))]
              :when cycle]
          cycle))))

(flow/reg-sub ::orphaned-children-ids (fn [items _] (orphaned-children-ids items)) (fn [file-id] [:items.state/parent-children file-id]))
(flow/reg-sub ::children-cycles (fn [items _] (children-cycles items)) (fn [file-id] [:items.state/parent-children file-id]))
