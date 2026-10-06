(ns board.limit.state
  "The callout that warns a board is getting too large for the canvas to stay
  fast. Dismissing it hides it for 30 days; the time is kept in the user's data
  of the board (its user item). Original: board.limit.state (main.js:327573-327600,
  496879-496890: item-count, dismissed?, show-limit-callout?, dismiss-callout,
  reset-dismissed-timestamp)."
  (:require [app.transit :as transit]
            [items.state :as items]
            [items.state.user-items :as user-items]
            [uni.flow :as flow]))

(def threshold
  "The callout shows above this many items. Original: pth."
  9500)

(def dismissed-for-days "Original: HHa(30)." 30)

(def ^:private dismissed-path [:limit-callout-dismissed])

(flow/reg-sub ::item-count
              ;; The board's items that are neither deleted nor removed. Original: lth (D1).
              (fn [children _file-id]
                (count (remove #(or (items/deleted? %) (items/removed? %)) (vals children))))
              (fn [file-id] [::items/parent-children file-id]))

(defn- parse [s]
  (when (string? s) (try (transit/parse-date-time s) (catch :default _ nil))))

(flow/reg-sub ::dismissed?
              ;; Whether the callout was dismissed within the last 30 days. Original: nth.
              (fn [user-item _file-id]
                (when-let [at (parse (get-in user-item (into [:data] dismissed-path)))]
                  (let [limit (- (.getTime (transit/now)) (* dismissed-for-days 24 60 60 1000))]
                    (< limit (.getTime at)))))
              (fn [file-id] [::user-items/file-user-item file-id]))

(flow/reg-sub ::show-limit-callout?
              ;; Original: pth.
              (fn [{:keys [n dismissed?]} _file-id] (and (> n threshold) (not dismissed?)))
              (fn [file-id] {:n [::item-count file-id] :dismissed? [::dismissed? file-id]}))

(defn- set-dismissed [db file-id value]
  (user-items/assoc-in-user-item-data db (flow/sub db ::user-items/file-user-item file-id)
                                      dismissed-path value))

(defn dismiss-callout
  "Hides the callout for 30 days. Original: qth."
  [db file-id]
  (set-dismissed db file-id (transit/format-date-time (transit/now))))

(defn reset-dismissed-timestamp
  "Shows the callout again. Original: rth."
  [db file-id]
  (set-dismissed db file-id nil))

(flow/reg-event ::dismiss-callout dismiss-callout)
(flow/reg-event ::reset-dismissed-timestamp reset-dismissed-timestamp)
