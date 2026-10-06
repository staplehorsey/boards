(ns board.connector.state.label
  "A connector whose empty label is being edited keeps room for the label's
  \"Add text\" hint: the line breaks around it, and the label's handle shows.
  The connector is drawn that way from a render copy while the label is
  edited; nothing is saved until there is text. Original: the editing render
  of tBd (d7c: the label's rect even without text)."
  (:require [board.connector.model :as model]
            [board.input.state]
            [board.object.render :as render]
            [board.object.state.transient :as transient]
            [items.state :as items]
            [red.hooks :as hooks]
            [theme.state]
            [uni.flow :as flow]))

(defn- connector? [o] (= :connector (get-in o [:data :object-type])))

(defn- lookup [db] #(items/get-item db %))

(hooks/add-hook :board.input.state/did-set-input-object-id ::start
                (fn [db id]
                  (let [c (items/get-item db id)]
                    (if (and c (connector? c) (not (:deleted c)) (not (render/has-text? c)))
                      (transient/upsert db (model/reroute (assoc-in c [:data :label-placeholder?] true)
                                                          (lookup db)
                                                          (flow/sub db :theme.state/theme (:parent-id c))
                                                          (model/items-siblings (get-in db [:items (:parent-id c) :woc :items]))))
                      db))))

(hooks/add-hook :board.input.state/did-unset-input-object-id ::stop
                (fn [db id]
                  (let [c (items/get-item db id)]
                    (if (and c (connector? c)) (transient/upsert db c) db))))
