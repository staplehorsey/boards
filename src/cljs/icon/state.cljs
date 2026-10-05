(ns icon.state
  "The icon library: icon SVGs come in partitions (JSON files) loaded on
  demand. Original: icon.state (main.js:229940-230040, 455080-455160).
  TODO(port): the icon index (match-icon, search) and the partition table
  (nUd); no partition file ships with the local app, so a request for one
  only records nothing, as the original does for an unknown partition."
  (:require [uni.flow :as flow]))

(def ^:private partition-urls
  "Partition -> JSON url. Original: nUd."
  {})

(flow/reg-sub ::root ::root)
(flow/reg-sub ::partitions (fn [root _] (::partitions root)) [::root])
(flow/reg-sub ::loading? (fn [partitions _] (boolean (some #{:loading} (vals partitions)))) [::partitions])

(defonce ^{:private true
           :doc "partition -> the partitions map it was last requested against. The
  original sub is cached and re-runs (and asks again) only when the
  partitions change; `flow/sub` isn't cached, so this keeps that."}
  requested (atom {}))

(flow/reg-sub ::partition-svgs
              ;; Original: jUd. Reading a partition that isn't there asks for it.
              (fn [partitions partition]
                (let [v (get partitions partition)]
                  (cond
                    (#{:loading :error} v) nil
                    (some? v) v
                    :else (do (when-not (identical? partitions (get @requested partition ::none))
                                (swap! requested assoc partition partitions)
                                (flow/dispatch ::load-icons partition :quiet))
                              nil))))
              [::partitions])

(flow/reg-sub ::icon-svg
              ;; Original: $W.kUd.
              (fn [svgs _partition icon-name] (get svgs (keyword icon-name)))
              (fn [partition _icon-name] [::partition-svgs partition]))

(defonce ^{:doc "partition -> icon name -> callbacks waiting for the icon to load. Original: lUd."}
  waiters (atom nil))

(defn wait-for-icon!
  "Calls `on-load` with the icon's hiccup once its partition loads."
  [partition icon-name on-load]
  (when on-load
    (swap! waiters update-in [partition icon-name] (fnil conj []) on-load)))

(defn did-load-icons
  "Original: mUd (also resolves icons waiting on the partition)."
  [db partition {:keys [success body]}]
  (let [db (assoc-in db [::root ::partitions partition] (if success body :error))]
    (when success
      (when-let [waiting (get @waiters partition)]
        (doseq [[icon-name fs] waiting
                :let [svg (flow/sub db ::icon-svg partition icon-name)]
                :when svg
                f (remove nil? fs)]
          (js/setTimeout #(f svg)))
        (swap! waiters dissoc partition)))
    db))

(flow/reg-event ::did-load-icons did-load-icons)

(defn load-icons
  "Original: iUd."
  [db partition]
  (if (or (get (flow/sub db ::partitions) partition) (not (get partition-urls partition)))
    db
    (let [url (get partition-urls partition)]
      (-> (js/fetch url)
          (.then #(.json %))
          (.then #(flow/dispatch ::did-load-icons partition {:success true :body (js->clj % :keywordize-keys true)}))
          (.catch #(flow/dispatch ::did-load-icons partition {:success false})))
      (assoc-in db [::root ::partitions partition] :loading))))

(flow/reg-event ::load-icons load-icons)
