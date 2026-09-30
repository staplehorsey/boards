(ns items.state.rename
  "Inline renaming of items (in the navbar, title bar, or folder pages)."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::root (fn [db & path] (let [data (::data db)] (if (seq path) (get-in data path) data))))
(flow/reg-sub ::rename-context :context [::root])
(flow/reg-sub ::renaming-item-id :item-id [::root])
(flow/reg-sub ::renaming-item? (fn [[item-id context] id ctx] (and (= id item-id) (= ctx context)))
              [[::renaming-item-id] [::rename-context]])
