(ns items.explorer.state
  "Folder listing state: sort mode and order, display mode, and how many
  items are rendered. Original: items.explorer.state (main.js:346795-346832,
  504845-504860)."
  (:require [items.state :as items]
            [uni.flow :as flow]))

(flow/reg-sub ::display-mode
              ;; The original reads the active workspace's user item data
              ;; (Uuc) and writes it with Wuc
              ;; (:workspace.state.user-item/assoc-in-active-workspace-user-item-data).
              ;; TODO(port): keep it in the user item data once that is ported.
              (fn [db _] (or (get-in db [::user-item-data :folder :display-mode]) :grid)))

(defn set-display-mode
  "Original: qai."
  [db mode]
  (assoc-in db [::user-item-data :folder :display-mode] mode))

(flow/reg-event ::set-display-mode set-display-mode)

;; The original reads the item's user item (ZG); the local library keeps
;; these in the item data.
(flow/reg-sub ::sort-reversed? (fn [item _] (get-in item [:data :sort-reversed?])) (fn [id] [::items/item id]))
(flow/reg-sub ::sort-mode (fn [item _] (get-in item [:data :sort-mode] :created)) (fn [id] [::items/item id]))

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
