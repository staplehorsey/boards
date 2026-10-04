(ns board.object.state.lock
  "Locking objects: a locked object stays put and can't be edited until
  unlocked. Original: board.object.state.lock (wHg, main.js:488997)."
  (:require [board.group.state.upd :as group]
            [board.input.state :as input]
            [board.object.state.upd :as upd]
            [board.selection.state]
            [board.undo.state :as undo]
            [items.state :as items]
            [uni.flow :as flow]))

(defmulti lockable?
  "Whether an object can be locked. Original: JIg (board.object.model)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod lockable? :default [_] true)

(defn- lock-ids [db vk ids lock?]
  (reduce (fn [db id]
            (let [object (items/get-item db id)]
              (if (and object (lockable? object))
                (let [db (if (flow/sub db ::input/is-input-object-id? id vk) (input/unset-input-object-id db) db)
                      db (upd/update-object db (if lock?
                                                 (assoc-in object [:data :locked] true)
                                                 (update object :data dissoc :locked)))]
                  (if (= :group (get-in object [:data :object-type]))
                    (lock-ids db vk (map :item-id (group/children db (:parent-id object) id)) lock?)
                    db))
                db)))
          db ids))

(defn lock-object-ids
  "Locks (or unlocks) objects `ids`, with a group's children. Original: wHg."
  [db vk ids lock?]
  (undo/reg-checkpoint (lock-ids db vk ids lock?) :operation :undo/toggle-lock))

(flow/reg-event ::lock-object-ids lock-object-ids)

(defn lock-unlock-selected-objects
  "Unlocks the selection if any of it is locked, else locks it. Original: xHg."
  [db vk]
  (let [objects (flow/sub db :board.selection.state/selected-objects vk)]
    (lock-object-ids db vk (map :item-id objects) (not (some #(get-in % [:data :locked]) objects)))))

(flow/reg-event ::lock-unlock-selected-objects lock-unlock-selected-objects)
