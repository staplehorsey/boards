(ns items.state.rename
  "Inline renaming of items (in the navbar, title bar, or folder pages)."
  (:require [items.model :as model]
            [items.state.ops :as ops]
            [uni.flow :as flow]))

(flow/reg-sub ::root (fn [db & path] (let [data (::data db)] (if (seq path) (get-in data path) data))))
(flow/reg-sub ::rename-context :context [::root])
(flow/reg-sub ::renaming-item-id :item-id [::root])
(flow/reg-sub ::renaming-item? (fn [[item-id context] id ctx] (and (= id item-id) (= ctx context)))
              [[::renaming-item-id] [::rename-context]])

(flow/reg-sub ::rename-item-id? (fn [id item-id] (and (some? item-id) (= item-id id))) [::root :item-id])
(flow/reg-sub ::rename-context? (fn [context c] (and (some? c) (= c context))) [::rename-context])

(defn begin-rename-item
  "Original: iV."
  ([db item context] (begin-rename-item db item context nil))
  ([db {:keys [item-id]} context options]
   (update db ::data assoc :item-id item-id :context context :options options)))

(defn finish-rename-item
  "Ends renaming, if `item-id` is being renamed in `context`. Original: xY."
  ([db] (finish-rename-item db (get-in db [::data :item-id])))
  ([db item-id] (finish-rename-item db item-id (get-in db [::data :context])))
  ([db item-id context]
   (if (and (= item-id (get-in db [::data :item-id])) (= context (get-in db [::data :context])))
     (assoc db ::data {})
     db)))

(defn rename-item
  "Sets the item's name. Original: Msc."
  [db item-id title]
  (ops/update-item db item-id model/rename-item title))

(flow/reg-event ::begin-rename-item begin-rename-item)
(flow/reg-event ::finish-rename-item finish-rename-item)
(flow/reg-event ::rename-item rename-item)
(flow/reg-event ::update-options (fn [db f & args] (if (::data db) (apply update-in db [::data :options] f args) db)))
