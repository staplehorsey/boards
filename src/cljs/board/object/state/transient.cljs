(ns board.object.state.transient
  "The render copy of each board's objects, by board id then object id.
  Synced objects land here and the canvas draws from it; editing gestures
  upsert provisional versions."
  (:require [board.object.state.spatial :as spatial]
            [reagent.core :as r]
            [uni.flow :as flow]))

(flow/reg-sub ::objects ::objects)
(flow/reg-sub ::object (fn [objects parent-id object-id] (get-in objects [parent-id object-id])) [::objects])

(defn upsert [db {:keys [parent-id item-id] :as object}]
  (-> db
      (assoc-in [::objects parent-id item-id] object)
      (update-in [::spatial parent-id] spatial/add object)))

(defn remove-object [db {:keys [parent-id item-id]}]
  (-> db
      (update-in [::objects parent-id] dissoc item-id)
      (update-in [::spatial parent-id] spatial/remove-id item-id)))

(defn clear [db parent-id]
  (-> db (update ::objects dissoc parent-id) (update ::spatial dissoc parent-id)))

(defn near
  "The render copies of board `parent-id` around board point `pos`, within
  `margin` (see board.object.state.spatial/near)."
  [db parent-id pos margin]
  (spatial/near (get-in db [::spatial parent-id]) (get-in db [::objects parent-id]) pos margin))

(flow/reg-event ::upsert upsert)
(flow/reg-event ::remove-object remove-object)
(flow/reg-event ::clear clear)
(flow/reg-sub ::spatial (fn [db parent-id] (get-in db [::spatial parent-id])))
(flow/reg-sub ::board-objects (fn [objects parent-id] (get objects parent-id)) [::objects])

;; ---------------------------------------------------------------------------
;; One object's render copy, as a reactive value of its own
;;
;; Every object's sprite reads its render copy. Read through a subscription of
;; all the render copies, a change of one (a keystroke in a note, a move) ran
;; the subscription of every object of the board. Here a watch on the db
;; compares the render copies after each change and sets only the changed
;; objects' values.

(defonce ^:private refs (atom {}))

(defn- sync-refs! [_ _ old new]
  (let [before (::objects old) after (::objects new)]
    (when-not (identical? before after)
      (doseq [[board-id by-id] @refs
              :let [b (get before board-id) a (get after board-id)]
              :when (not (identical? b a))
              [id ref] by-id
              :let [o (get a id)]
              :when (not (identical? o (get b id)))]
        (reset! ref o)))))

(defonce ^:private watching
  (add-watch flow/app-db ::object-refs sync-refs!))

(defn object-ref
  "A reactive value holding the render copy of object `object-id` of board
  `parent-id`, set only when that object's copy changes."
  [parent-id object-id]
  (or (get-in @refs [parent-id object-id])
      (let [ref (r/atom (get-in (flow/db-now) [::objects parent-id object-id]))]
        (swap! refs assoc-in [parent-id object-id] ref)
        ref)))
