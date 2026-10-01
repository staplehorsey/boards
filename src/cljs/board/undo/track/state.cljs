(ns board.undo.track.state
  "The board's journal of object changes since the last undo checkpoint:
  [:items board-id :woc :undoable-changes], each {:item-id :parent-id
  :item-type :apply after :revert before}. Original: board.undo.track.state
  (main.js:220180-220200, 448900-448980)."
  (:require [uni.flow :as flow]))

(def ^:dynamic *tracking?* true)

(defn- changes-path [parent-id] [:items parent-id :woc :undoable-changes])

(defn reg-change
  "Records that `before` became `after` (either may be nil)."
  [db before after]
  (let [{:keys [parent-id item-id item-type]} (or after before)]
    (if (and *tracking?* parent-id (not= before after))
      (update-in db (changes-path parent-id) (fnil conj [])
                 {:item-id item-id :parent-id parent-id :item-type item-type :apply after :revert before})
      db)))

(flow/reg-event ::reg-change reg-change)

(defn take-changes
  "The pending changes of board `parent-id`, merged per item (first revert,
  last apply), and the db without them."
  [db parent-id]
  (let [changes (get-in db (changes-path parent-id))
        merged (reduce (fn [acc {:keys [item-id] :as c}]
                         (if-let [i (get-in acc [:index item-id])]
                           (assoc-in acc [:changes i :apply] (:apply c))
                           (-> acc
                               (assoc-in [:index item-id] (count (:changes acc)))
                               (update :changes conj c))))
                       {:index {} :changes []}
                       changes)]
    [(vec (remove #(= (:apply %) (:revert %)) (:changes merged)))
     (assoc-in db (changes-path parent-id) [])]))
