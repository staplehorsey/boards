(ns items.state.select
  "The selected item: the file, folder, or other item the user has open.

      {::selected-item-id id, ::selected-item-time ms, ::no-item-selected? bool}

  Selecting dispatches on item type (`select-item`); each type then calls
  `select` for the shared bookkeeping, which fires ::did-select-item-hook."
  (:require [items.state]
            [red.hooks :as hooks]
            [uni.flow :as flow]))

(defn item-id [db] (::selected-item-id db))
(defn no-item-selected? [db] (::no-item-selected? db))

(flow/reg-sub ::item-id item-id)
(flow/reg-sub ::selected-item-id? (fn [selected id] (when (some? id) (= selected id))) [::item-id])
(flow/reg-sub ::no-item-selected? no-item-selected?)
(flow/reg-sub ::item identity [:items.state/item [::item-id]])
(flow/reg-sub ::owned? :owned? [::item])
(flow/reg-sub ::selected-item-time ::selected-item-time)

(defmulti will-unselect-item
  "Cleanup for the previously selected item, by item type."
  (fn [_db item _next] (:item-type item)))
(defmethod will-unselect-item :default [db _ _] db)

(defn- remember-selected-file!
  "Remembers the last opened file per workspace across sessions."
  [workspace-id item-id]
  (when workspace-id
    (try (js/localStorage.setItem (str "whFID-" workspace-id) (str item-id))
         (catch :default _))))

(defn select
  "Records `item` as selected (unless it already is) and runs ::did-select-item-hook."
  [db {:keys [item-id] :as item} opts]
  (let [previous (flow/sub db ::item)]
    (if (not= (:item-id previous) item-id)
      (let [db (-> (will-unselect-item db previous item)
                   (assoc ::selected-item-id item-id
                          ::selected-item-time (js/Date.now)
                          ::no-item-selected? false))]
        (remember-selected-file! (flow/sub db :items.state/item-head-workspace-id item) item-id)
        (-> (dissoc db :items.state.default/clear-default-item?)
            (hooks/apply-hooks ::did-select-item-hook previous item opts)))
      db)))

(defmulti select-item
  "Opens `item`, by item type."
  (fn [_db item _opts] (:item-type item)))

(defmethod select-item :default [db item _]
  (js/console.warn (str "No select-item implementation for item type " (:item-type item)) item)
  db)

(flow/reg-event ::select-item select-item)

(defn clear-selection
  "Unselects the current item (e.g. when leaving the pane layout)."
  [db]
  (let [previous (flow/sub db ::item)]
    (-> (will-unselect-item db previous nil)
        (dissoc ::selected-item-id ::selected-item-time)
        (assoc ::no-item-selected? true))))
