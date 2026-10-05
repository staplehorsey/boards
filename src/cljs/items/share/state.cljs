(ns items.share.state
  "Whether the share menu (the export dialog under the titlebar's Export
  button) is open, and its tab. Original: items.share.state (show-share-menu,
  hide-share-menu; main.js:349955 Vfi, 349893 Tfi). The local build has the
  Export and Print tabs only (src/bridge.js removes Share and Embed)."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::share-menu (fn [db] (::share-menu db)))
(flow/reg-sub ::open? (fn [db] (some? (::share-menu db))))

(defn show-share-menu
  "Original: items.share.state/show-share-menu {:initial-tab :export}."
  [db {:keys [initial-tab] :or {initial-tab :export}}]
  (assoc db ::share-menu {:tab initial-tab}))

(defn hide-share-menu [db] (dissoc db ::share-menu))

(flow/reg-event ::show-share-menu show-share-menu)
(flow/reg-event ::hide-share-menu hide-share-menu)
(flow/reg-event ::toggle-share-menu
                (fn [db opts] (if (::share-menu db) (hide-share-menu db) (show-share-menu db opts))))
