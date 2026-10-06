(ns items.export.state
  "Whether the export dialog under the titlebar's Export button is open, and its
  tab. Derived from the original share menu state (show-share-menu,
  hide-share-menu; main.js:349955 Vfi, 349893 Tfi). The local build has the
  Export and Print tabs only (src/bridge.js removes Share and Embed); the Share
  dialog is items.share.*."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::export-menu (fn [db] (::export-menu db)))
(flow/reg-sub ::open? (fn [db] (some? (::export-menu db))))

(defn show-export-menu
  "Original: items.export.state/show-export-menu {:initial-tab :export}."
  [db {:keys [initial-tab] :or {initial-tab :export}}]
  (assoc db ::export-menu {:tab initial-tab}))

(defn hide-export-menu [db] (dissoc db ::export-menu))

(flow/reg-event ::show-export-menu show-export-menu)
(flow/reg-event ::hide-export-menu hide-export-menu)
(flow/reg-event ::toggle-export-menu
                (fn [db opts] (if (::export-menu db) (hide-export-menu db) (show-export-menu db opts))))
