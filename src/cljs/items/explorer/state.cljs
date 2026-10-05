(ns items.explorer.state
  "Folder listing state: sort mode and order, display mode, and how many
  items are rendered. Original: items.explorer.state (main.js:346795-346832,
  504845-504860)."
  (:require [items.state.user-items :as user-items]
            [uni.flow :as flow]
            [workspace.state.user-item]))

;; The display mode is kept in the active workspace's user item.
(flow/reg-sub ::display-mode
              (fn [user-item _] (or (get-in user-item [:data :folder :display-mode]) :grid))
              [:workspace.state.user-item/active-workspace-user-item])

(defn set-display-mode
  "Original: qai."
  [db mode]
  (workspace.state.user-item/assoc-in-active-workspace-user-item-data db [:folder :display-mode] mode))

(flow/reg-event ::set-display-mode set-display-mode)

;; The sort is kept in the folder's user item ({:parent-id :item-id}).
(flow/reg-sub ::sort-reversed? (fn [user-item _] (get-in user-item [:data :sort-reversed?]))
              (fn [item] [::user-items/user-item item]))
(flow/reg-sub ::sort-mode (fn [user-item _] (get-in user-item [:data :sort-mode] :created))
              (fn [item] [::user-items/user-item item]))

(defn set-sort-mode
  "Sorts `item`'s children by `mode` (nil: manually). Choosing the current
  mode again reverses the order. Original: tai."
  [db item mode]
  (let [reversed? (if (= mode (flow/sub db ::sort-mode item))
                    (not (flow/sub db ::sort-reversed? item))
                    false)]
    (user-items/update-user-item-data db item assoc :sort-mode mode :sort-reversed? reversed?)))

(flow/reg-event ::set-sort-mode set-sort-mode)

(flow/reg-sub ::rendered-items-count (fn [db _] (get db ::rendered 100)))

(defn increase-rendered-items
  "Original: wai."
  [db]
  (update db ::rendered #(if % (+ % 100) 200)))

(flow/reg-event ::increase-rendered-items increase-rendered-items)

(defn decrease-rendered-items
  "Original: xai."
  [db]
  (update db ::rendered #(if % (max (- % 100) 100) 100)))

(flow/reg-event ::decrease-rendered-items decrease-rendered-items)

(defn reset-rendered-items
  "Original: yai."
  [db]
  (assoc db ::rendered 100))

(flow/reg-event ::reset-rendered-items reset-rendered-items)
