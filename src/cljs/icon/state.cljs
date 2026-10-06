(ns icon.state
  "The icon library: icon SVGs come in partitions (JSON files) loaded on
  demand. Original: icon.state (main.js:229940-230040, 455080-455160).
  The local app ships the icon index (icons_<hash>.json) but none of the partition files
  the table nUd names, so a request for one records nothing and no icon draws, as in the
  reference (scenarios 467 and 470)."
  (:require [board.placeholder.state]
            [clojure.string :as str]
            [uni.flow :as flow]))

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

;; ---------------------------------------------------------------------------
;; Icon pickers. Each picker instance (:icon-picker/board-toolbar, …) keeps
;; its search and icon decoration under its id in the root.
;; The original's icon index (:icon.state/init, load-index-res: sets, tags, recent icons) filters,
;; focuses and groups the icons and sets; it loads only when signed in. Its icons live in the
;; partitions the app doesn't ship (see above), so even with it a picker would list names
;; that can't draw: pickers stay empty, as here and in the local reference.

(defn- update-instance
  "Original: SUd."
  [db id k v]
  (assoc-in db [::root id k] v))

(flow/reg-sub ::instance-root
              ;; Original: RUd.
              (fn [root _ id] (get root id))
              [::root])

(flow/reg-sub ::icon-deco
              ;; Original: TUd.
              (fn [inst _] (or (:deco inst) :multicolor))
              (fn [id] [::instance-root id]))

(flow/reg-sub ::search-query
              ;; Original: UUd.
              (fn [inst _] (:query inst))
              (fn [id] [::instance-root id]))

(flow/reg-sub ::sets-first?
              ;; Whether the sets list goes above the icons. Original: YUd.
              (fn [q _] (some-> q str/trim not-empty boolean))
              (fn [id] [::search-query id]))

(flow/reg-sub ::selected-set
              ;; Original: bVd (a set of the index).
              (fn [_ _] nil))

(flow/reg-sub ::filtered-sets
              ;; Original: qVd (the index's sets matching the search).
              (fn [_ _] nil))

(flow/reg-sub ::filtered-icons
              ;; Original: rVd (the index's icons matching the search).
              (fn [_ _] nil))

(flow/reg-sub ::group-current-icons?
              ;; Original: hVd.
              (fn [_ _] false))

(defn set-icon-deco
  "Original: JVd. (Then the original updates the filters.)"
  [db id deco]
  (update-instance db id :deco deco))

(flow/reg-event ::set-icon-deco set-icon-deco)

(defn update-filters
  "Original: HVd. It filters the index's icons and sets by the search, the selected set and the
  decoration; with no index (see above) there is nothing to filter."
  [db _id & _]
  db)

(flow/reg-event ::update-filters update-filters)

(defn search
  "Original: hWd. (The original also reports the search as a usage event.)"
  [db id query & {:keys [deco instant? selected-icon-name]}]
  (let [db (cond-> db
             (not instant?) (flow/dispatch-debounced 200 ::update-filters id :selected-icon-name selected-icon-name))
        db (cond-> (update-instance db id :query query)
             deco (update-instance id :deco deco))]
    (cond-> db
      instant? (update-filters id :selected-icon-name selected-icon-name))))

(flow/reg-event ::search search)

(defn reset-tool
  "Clears picker `id`'s search (keeping its decoration) and the board's
  placeholder. Original: lU."
  [db id & {:keys [presets deco default-search]}]
  (-> (update-instance db id :presets presets)
      (search id (or default-search "") :deco deco :instant? true)
      (board.placeholder.state/update-placeholder-object nil)))

(flow/reg-event ::reset-tool reset-tool)
