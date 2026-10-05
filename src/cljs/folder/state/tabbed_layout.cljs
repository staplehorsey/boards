(ns folder.state.tabbed-layout
  "A folder's tabbed layout: a folder becomes a tabbed folder (its items the
  tabs) and back by changing its item type, the children staying where they
  are. Original: folder.state.tabbed-layout (tabbed-layout?, toggle-layout,
  toggle-tabbed-layout, toggle-with-confirm-if-needed; main.js:235841-235870,
  457764-457790).

  The original asks \"Change folder layout for everyone?\" (tyi) before
  changing a folder that is shared; every local folder is private, so the
  toggle always goes straight through. The original build has no menu entry
  for it either (only the events), so this has none."
  (:require [items.state :as items]
            [multipage.state]
            [uni.flow :as flow]))

(flow/reg-sub ::tabbed-layout? (fn [item] (= :multipage (:item-type item))) (fn [id] [:items.state/item id]))

(defn toggle-tabbed-layout
  "Original: kae."
  [db folder-id]
  (if-let [item (items/get-item db folder-id)]
    (if (#{:folder :multipage} (:item-type item))
      (items/upsert-item-and-sync db (assoc item :item-type (if (= :multipage (:item-type item)) :folder :multipage)))
      db)
    db))

(flow/reg-event ::toggle-tabbed-layout toggle-tabbed-layout)
(flow/reg-event ::toggle-with-confirm-if-needed toggle-tabbed-layout)
